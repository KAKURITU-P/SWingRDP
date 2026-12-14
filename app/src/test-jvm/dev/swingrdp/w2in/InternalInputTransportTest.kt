// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import dev.swingrdp.integration.InputDispatcher
import dev.w2in.core.DisplayConfig
import dev.w2in.core.InputEvent
import dev.w2in.core.InputTransport
import dev.w2in.core.PackageIdentity
import dev.w2in.core.PackageStorage
import dev.w2in.core.PermissionRequest
import dev.w2in.core.PointerButton
import dev.w2in.core.TransportState
import dev.w2in.core.Viewport
import dev.w2in.core.W2inPermission
import dev.w2in.core.W2inSession
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InternalInputTransportTest {
    private class RecordingSink : InputDispatcher.Sink {
        val events = mutableListOf<String>()
        override fun key(scanCode: Int, down: Boolean, extended: Boolean) {
            events += "key:$scanCode:$down:$extended"
        }

        override fun button(button: Int, down: Boolean) {
            events += "button:$button:$down"
        }

        override fun move(dx: Int, dy: Int) {
            events += "move:$dx:$dy"
        }

        override fun wheel(dx: Int, dy: Int) {
            events += "wheel:$dx:$dy"
        }

        override fun unicode(codePoint: Int) {
            events += "unicode:$codePoint"
        }
    }

    private class TransportListener : InputTransport.Listener {
        val states = mutableListOf<String>()
        override fun onState(state: TransportState, detail: String?) {
            states += "${state.name}:${detail ?: ""}"
        }

        override fun onConfig(config: DisplayConfig) {}
    }

    private fun dispatcher(sink: InputDispatcher.Sink = RecordingSink()): InputDispatcher =
        InputDispatcher().apply {
            setSink(sink)
            setInteractive(true)
        }

    @Test
    fun typedEventsReachTheSinkOnce() {
        val sink = RecordingSink()
        val dispatcher = dispatcher(sink)
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        assertEquals(TransportState.CONNECTED, transport.state)

        assertTrue(transport.send(InputEvent.Key(30, true, false)))
        assertTrue(transport.send(InputEvent.Text('あ'.code)))
        assertTrue(transport.send(InputEvent.PointerMove(4, -3)))
        assertTrue(transport.send(InputEvent.PointerButtonEvent(PointerButton.LEFT, true)))
        assertTrue(transport.send(InputEvent.PointerButtonEvent(PointerButton.LEFT, false)))
        assertTrue(transport.send(InputEvent.PointerClick(PointerButton.RIGHT)))
        assertTrue(transport.send(InputEvent.Wheel(0, 120)))

        assertEquals(
            listOf(
                "key:30:true:false",
                "unicode:12354",
                "move:4:-3",
                "button:1:true",
                "button:1:false",
                "button:2:true",
                "button:2:false",
                "wheel:0:120",
            ),
            sink.events,
        )
    }

    @Test
    fun rejectsInputWhenAnotherSourceOwnsTheDispatcher() {
        val sink = RecordingSink()
        val dispatcher = dispatcher(sink)
        val panel = dispatcher.tryAcquire()
        assertNotNull(panel)
        val transport = InternalInputTransport(dispatcher)
        val listener = TransportListener()
        transport.start(listener)

        assertEquals(TransportState.DISCONNECTED, transport.state)
        assertFalse(transport.send(InputEvent.Key(30, true, false)))
        assertTrue(sink.events.isEmpty())
        assertEquals(listOf("DISCONNECTED:input is owned by another source"), listener.states)
        panel!!.close()
    }

    @Test
    fun ownershipLossIsReportedAndHeldInputIsReleased() {
        val sink = RecordingSink()
        val dispatcher = dispatcher(sink)
        val transport = InternalInputTransport(dispatcher)
        val listener = TransportListener()
        transport.start(listener)
        assertTrue(transport.send(InputEvent.Key(30, true, false)))

        val next = dispatcher.replaceOwner()
        assertTrue(next.isActive())
        assertFalse(transport.send(InputEvent.Key(30, false, false)))
        assertEquals(TransportState.DISCONNECTED, transport.state)
        assertTrue(listener.states.any { it.startsWith("DISCONNECTED:input ownership lost") })
        // replaceOwner released the held key before the stale up arrived.
        assertEquals(listOf("key:30:true:false", "key:30:false:false"), sink.events)
        next.close()
    }

    @Test
    fun takeOverPolicyReplacesTheOwnerAndReleasesOldInput() {
        val sink = RecordingSink()
        val dispatcher = dispatcher(sink)
        val panel = dispatcher.tryAcquire()
        assertNotNull(panel)
        assertTrue(panel!!.key(30, true, false, 0))

        val transport = InternalInputTransport(dispatcher, InternalInputTransport.Ownership.TAKE_OVER)
        transport.start(TransportListener())

        assertEquals(TransportState.CONNECTED, transport.state)
        assertFalse(panel.isActive())
        assertTrue(transport.send(InputEvent.Key(31, true, false)))
        assertEquals(
            listOf("key:30:true:false", "key:30:false:false", "key:31:true:false"),
            sink.events,
        )
    }

    @Test
    fun waitPolicyDoesNotStealFromALegacyPeer() {
        val dispatcher = dispatcher()
        val legacy = dispatcher.tryAcquire()
        assertNotNull(legacy)
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        assertEquals(TransportState.DISCONNECTED, transport.state)
        assertNull(dispatcher.tryAcquire())

        legacy!!.close()
        transport.retryNow()
        assertEquals(TransportState.CONNECTED, transport.state)
        assertTrue(transport.send(InputEvent.Key(30, true, false)))
    }

    @Test
    fun disconnectStopsOnlyTheInputTransport() {
        val dispatcher = dispatcher()
        val transport = InternalInputTransport(dispatcher)
        val listener = TransportListener()
        transport.start(listener)

        assertTrue(transport.send(InputEvent.Disconnect))
        assertEquals(TransportState.DISCONNECTED, transport.state)
        assertTrue(listener.states.last().startsWith("DISCONNECTED:disconnect requested by package"))
        // Ownership is free again; nothing about the RDP target was changed here.
        val next = dispatcher.tryAcquire()
        assertNotNull(next)
        next!!.close()
    }

    @Test
    fun displayTouchIsExplicitlyRejectedWhenTheHostCannotProvideIt() {
        val transport = InternalInputTransport(dispatcher())
        transport.start(TransportListener())
        assertFalse(transport.send(InputEvent.DisplayTouch(true)))
    }

    @Test
    fun displayTouchIsDelegatedWhenTheHostProvidesIt() {
        var requested: Boolean? = null
        val transport = InternalInputTransport(
            dispatcher(),
            InternalInputTransport.Ownership.WAIT,
        ) {
            requested = it
            true
        }
        transport.start(TransportListener())
        assertTrue(transport.send(InputEvent.DisplayTouch(true)))
        assertEquals(true, requested)
        assertTrue(transport.send(InputEvent.DisplayTouch(false)))
        assertEquals(false, requested)
    }

    @Test
    fun backgroundRejectsInputAndReleasesHeldKeys() {
        val sink = RecordingSink()
        val dispatcher = dispatcher(sink)
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        assertTrue(transport.send(InputEvent.Key(30, true, false)))

        dispatcher.setInteractive(false)
        assertFalse(transport.send(InputEvent.Key(31, true, false)))
        assertEquals(listOf("key:30:true:false", "key:30:false:false"), sink.events)
        // Ownership and target availability are separate: the transport stays connected.
        assertEquals(TransportState.CONNECTED, transport.state)

        dispatcher.setInteractive(true)
        transport.retryNow()
        assertEquals(TransportState.CONNECTED, transport.state)
        assertTrue(transport.send(InputEvent.Key(32, true, false)))
        assertEquals("key:32:true:false", sink.events.last())
    }

    @Test
    fun legacyPeerCannotTakeOverFromW2in() {
        val dispatcher = dispatcher()
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        assertEquals(TransportState.CONNECTED, transport.state)
        assertNull(dispatcher.tryAcquire())
    }

    @Test
    fun changingTheRdpSinkKeepsOwnershipAndReleasesHeldInput() {
        val first = RecordingSink()
        val dispatcher = dispatcher(first)
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        assertTrue(transport.send(InputEvent.Key(30, true, false)))

        val second = RecordingSink()
        dispatcher.setSink(second)
        assertEquals(listOf("key:30:true:false", "key:30:false:false"), first.events)
        // The transport still owns input; the RDP target changed underneath it.
        assertTrue(transport.send(InputEvent.Key(31, true, false)))
        assertEquals(listOf("key:31:true:false"), second.events)
    }

    @Test
    fun reconnectReacquiresOwnershipAfterSuspension() {
        val dispatcher = dispatcher()
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        assertTrue(transport.send(InputEvent.Key(30, true, false)))

        // Hiding the pane stops the transport but keeps the session state.
        transport.stop()
        assertEquals(TransportState.DISCONNECTED, transport.state)

        val pad = dispatcher.tryAcquire()
        assertNotNull(pad)
        transport.start(TransportListener())
        assertEquals(TransportState.DISCONNECTED, transport.state)

        pad!!.close()
        transport.retryNow()
        assertEquals(TransportState.CONNECTED, transport.state)
        assertTrue(transport.send(InputEvent.Key(31, true, false)))
    }

    @Test
    fun stopAndRestartAdvanceTheOwnershipGeneration() {
        val dispatcher = dispatcher()
        val transport = InternalInputTransport(dispatcher)
        val first = TransportListener()
        transport.start(first)
        val generation = transport.ownershipGeneration

        transport.stop()
        assertEquals(generation + 1, transport.ownershipGeneration)
        assertFalse(transport.send(InputEvent.Key(30, true, false)))

        val second = TransportListener()
        transport.start(second)
        assertTrue(transport.send(InputEvent.Key(30, true, false)))
        assertEquals("DISCONNECTED:stopped", first.states.last())
        assertFalse(second.states.any { it.startsWith("DISCONNECTED") })
    }

    @Test
    fun sessionRollsBackTheLedgerWhenTheDispatcherRejectsInput() {
        val sink = RecordingSink()
        val dispatcher = dispatcher(sink)
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        val session = session(transport)

        assertTrue(
            session.handleWebMessage(
                """{"v":1,"type":"client.hello","protocolVersion":1}""",
            ).getBoolean("ok"),
        )

        val next = dispatcher.replaceOwner()
        val rejected = session.handleWebMessage("""{"v":1,"type":"key.down","code":30}""")
        assertFalse(rejected.getBoolean("ok"))
        assertEquals("NOT_CONNECTED", rejected.getJSONObject("error").getString("code"))

        next.close()
        transport.retryNow()
        assertEquals(TransportState.CONNECTED, transport.state)
        assertTrue(session.handleWebMessage("""{"v":1,"type":"key.down","code":30}""").getBoolean("ok"))
        assertEquals(1, sink.events.count { it == "key:30:true:false" })
    }

    @Test
    fun sessionStopReleasesHeldInputBeforeTheTransportStops() {
        val sink = RecordingSink()
        val dispatcher = dispatcher(sink)
        val transport = InternalInputTransport(dispatcher)
        transport.start(TransportListener())
        val session = session(transport)
        assertTrue(
            session.handleWebMessage(
                """{"v":1,"type":"client.hello","protocolVersion":1}""",
            ).getBoolean("ok"),
        )
        assertTrue(session.handleWebMessage("""{"v":1,"type":"key.down","code":30}""").getBoolean("ok"))

        session.stop("test")

        assertEquals(listOf("key:30:true:false", "key:30:false:false"), sink.events)
        assertEquals(TransportState.DISCONNECTED, transport.state)
    }

    private fun session(transport: InputTransport): W2inSession = W2inSession(
        identity = PackageIdentity(
            id = "dev.test.input",
            name = "Test Input",
            version = "1.0.0",
            publisherId = null,
            publisherName = null,
            manifestSha256 = "0".repeat(64),
            signatureVerified = false,
            signerKeyId = null,
        ),
        declaredPermissions = listOf(PermissionRequest(W2inPermission.INPUT_KEYBOARD, true, "")),
        approvedPermissions = setOf(W2inPermission.INPUT_KEYBOARD),
        transport = transport,
        storage = object : PackageStorage {
            private val values = mutableMapOf<String, String>()
            override fun get(key: String): String? = values[key]
            override fun put(key: String, value: String): Boolean {
                values[key] = value
                return true
            }

            override fun remove(key: String) {
                values.remove(key)
            }

            override fun snapshot(): Map<String, String> = values.toMap()
        },
        listener = object : W2inSession.Listener {
            override fun toWeb(message: JSONObject) {}
            override fun onTransportState(state: TransportState, detail: String?) {}
            override fun onLog(level: String, message: String) {}
        },
        initialViewport = Viewport(400, 600, 1.0, 160, "portrait", 0),
    )
}
