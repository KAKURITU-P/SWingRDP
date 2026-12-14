/*
 * W2IN Web SDK 0.1 (Beta)
 *
 * Runtime が https://w2in.local/__w2in/sdk.js として配信する。パッケージに同梱しない。
 * このファイルはネイティブ bridge (`W2INNative.post`) だけを呼び、DOM 以外の権限を持たない。
 */
(function (global) {
  'use strict';

  if (global.W2IN) return;

  var listeners = Object.create(null);
  var pendingStorage = Object.create(null);
  var pendingDocuments = Object.create(null);
  var seq = 1;
  var documentSeq = 1;
  var ready = false;
  var session = null;
  var display = null;
  var transport = 'disconnected';
  var viewport = null;
  var permissions = [];
  var capabilities = [];
  var heldMods = Object.create(null);

  var codes = {
    ESC: 1, ENTER: 28, SPACE: 57, TAB: 15, BACKSPACE: 14, DELETE: 83,
    CTRL: 29, SHIFT: 42, ALT: 56, WIN: 91,
    F1: 59, F2: 60, F3: 61, F4: 62, F5: 63, F6: 64, F7: 65, F8: 66,
    F9: 67, F10: 68, F11: 87, F12: 88,
    UP: 72, DOWN: 80, LEFT: 75, RIGHT: 77,
    PAGEUP: 73, PAGEDOWN: 81, HOME: 71, END: 79,
    A: 30, B: 48, C: 46, D: 32, E: 18, F: 33, G: 34, H: 35, I: 23, J: 36,
    K: 37, L: 38, M: 50, N: 49, O: 24, P: 25, Q: 16, R: 19, S: 31, T: 20,
    U: 22, V: 47, W: 17, X: 45, Y: 21, Z: 44,
    '0': 11, '1': 2, '2': 3, '3': 4, '4': 5, '5': 6, '6': 7, '7': 8, '8': 9, '9': 10
  };

  var extendedCodes = {
    83: true, 72: true, 80: true, 75: true, 77: true,
    73: true, 81: true, 71: true, 79: true, 91: true
  };

  function log(message) {
    try {
      if (global.W2INNative && global.W2INNative.log) {
        global.W2INNative.log(String(message));
      }
    } catch (_) {
    }
  }

  function emit(type, payload) {
    var list = listeners[type] || [];
    for (var i = 0; i < list.length; i++) {
      try {
        list[i](payload);
      } catch (e) {
        log('listener error: ' + (e && e.message ? e.message : e));
      }
    }
    var all = listeners['*'] || [];
    for (var j = 0; j < all.length; j++) {
      try {
        all[j](type, payload);
      } catch (_) {
      }
    }
  }

  function post(message) {
    message.v = 1;
    if (!global.W2INNative || typeof global.W2INNative.post !== 'function') {
      log('native bridge is unavailable');
      return { ok: false, error: { code: 'bridge_unavailable', message: 'native bridge is unavailable' } };
    }
    try {
      var raw = global.W2INNative.post(JSON.stringify(message));
      return raw ? JSON.parse(raw) : { ok: false, error: { code: 'empty_ack', message: 'empty ack' } };
    } catch (e) {
      return { ok: false, error: { code: 'bridge_error', message: String(e) } };
    }
  }

  function requestDocument(message, timeoutMs) {
    return new Promise(function (resolve, reject) {
      var requestId = message.requestId;
      var timer = setTimeout(function () {
        delete pendingDocuments[requestId];
        reject(new Error('document request timed out'));
      }, timeoutMs || 120000);
      pendingDocuments[requestId] = { resolve: resolve, reject: reject, timer: timer };
      var ack = post(message);
      if (!ack || ack.ok === false) {
        clearTimeout(timer);
        delete pendingDocuments[requestId];
        reject(new Error(ack && ack.error ? ack.error.code : 'document request failed'));
      }
    });
  }

  function normalizedCode(code) {
    if (typeof code === 'number') return code;
    if (typeof code === 'string') {
      var upper = code.toUpperCase();
      if (Object.prototype.hasOwnProperty.call(codes, upper)) return codes[upper];
      var parsed = parseInt(code, 10);
      if (!isNaN(parsed)) return parsed;
    }
    return -1;
  }

  function keyEvent(type, code, extended) {
    var value = normalizedCode(code);
    if (value < 0 || value > 127) {
      log('invalid key code: ' + code);
      return {
        ok: false,
        error: { code: 'INVALID_ARGUMENT', detail: 'invalid_scancode', message: 'invalid key code' }
      };
    }
    return post({
      type: type,
      code: value,
      extended: typeof extended === 'boolean' ? extended : !!extendedCodes[value]
    });
  }

  function on(type, callback) {
    if (typeof callback !== 'function') return api;
    (listeners[type] || (listeners[type] = [])).push(callback);
    // Replay state for late subscribers.
    if (type === 'ready' && ready) setTimeout(function () { callback(session); }, 0);
    if (type === 'config' && display) setTimeout(function () { callback(display); }, 0);
    if (type === 'transport') setTimeout(function () { callback({ state: transport }); }, 0);
    if (type === 'viewport' && viewport) setTimeout(function () { callback(viewport); }, 0);
    if (type === 'permissions') setTimeout(function () { callback({ permissions: permissions.slice(), revoked: [] }); }, 0);
    if (type === 'capabilities') setTimeout(function () { callback(capabilities.slice()); }, 0);
    return api;
  }

  function off(type, callback) {
    var list = listeners[type];
    if (!list) return api;
    if (!callback) {
      delete listeners[type];
      return api;
    }
    var index = list.indexOf(callback);
    if (index >= 0) list.splice(index, 1);
    return api;
  }

  var api = {
    __sdk: true,
    version: '0.1',
    codes: codes,
    isExtended: function (code) { return !!extendedCodes[normalizedCode(code)]; },
    on: on,
    off: off,

    key: {
      down: function (code, extended) {
        var ack = keyEvent('key.down', code, extended);
        if (ack && ack.ok) heldMods[normalizedCode(code)] = (heldMods[normalizedCode(code)] || 0) + 1;
        return ack;
      },
      up: function (code, extended) {
        var ack = keyEvent('key.up', code, extended);
        var value = normalizedCode(code);
        if (heldMods[value]) {
          heldMods[value] -= 1;
          if (heldMods[value] <= 0) delete heldMods[value];
        }
        return ack;
      },
      tap: function (code, extended) {
        var value = normalizedCode(code);
        var downAck = keyEvent('key.down', value, extended);
        if (!downAck || !downAck.ok) return downAck;
        return keyEvent('key.up', value, extended);
      },
      chord: function (modifiers, code) {
        var pressed = [];
        var firstError = null;
        (modifiers || []).forEach(function (modifier) {
          var value = normalizedCode(modifier);
          if (value < 0) return;
          if (!heldMods[value]) {
            var ack = api.key.down(value);
            if (ack && ack.ok) {
              pressed.push(value);
            } else if (!firstError) {
              firstError = ack;
            }
          }
        });
        var tapAck = api.key.tap(code);
        if ((!tapAck || tapAck.ok === false) && !firstError) firstError = tapAck;
        pressed.reverse().forEach(function (value) {
          var upAck = api.key.up(value);
          if ((!upAck || upAck.ok === false) && !firstError) firstError = upAck;
        });
        return firstError || { ok: true };
      }
    },

    text: function (value) {
      var text = String(value == null ? '' : value);
      return post({ type: 'text', text: text });
    },

    pointer: {
      move: function (dx, dy) {
        // W2IN pointer units: no transport or host sensitivity here.
        return post({ type: 'pointer.move', dx: Math.round(dx), dy: Math.round(dy) });
      },
      button: function (button, down) {
        return post({ type: 'pointer.button', button: button === 'right' ? 'right' : 'left', down: !!down });
      },
      click: function (button) {
        return post({ type: 'pointer.click', button: button === 'right' ? 'right' : 'left' });
      },
      scroll: function (dx, dy) {
        return post({ type: 'wheel', dx: Math.round(dx), dy: Math.round(dy) });
      },
      wheel: function (dx, dy) {
        return api.pointer.scroll(dx, dy);
      }
    },

    displayTouch: function (enabled) {
      return post({ type: 'display.touch', enabled: !!enabled });
    },

    releaseAll: function () {
      heldMods = Object.create(null);
      return post({ type: 'input.releaseAll' });
    },

    disconnect: function () {
      return post({ type: 'session.disconnect' });
    },

    storage: {
      get: function (key) {
        return new Promise(function (resolve, reject) {
          var requestId = seq++;
          var timer = setTimeout(function () {
            delete pendingStorage[requestId];
            reject(new Error('storage timeout'));
          }, 5000);
          pendingStorage[requestId] = { resolve: resolve, reject: reject, timer: timer };
          var ack = post({ type: 'storage.get', requestId: requestId, key: String(key) });
          if (!ack.ok) {
            clearTimeout(timer);
            delete pendingStorage[requestId];
            reject(new Error(ack.error ? ack.error.message : 'storage failed'));
          }
        });
      },
      set: function (key, value) {
        return new Promise(function (resolve, reject) {
          var requestId = seq++;
          var timer = setTimeout(function () {
            delete pendingStorage[requestId];
            reject(new Error('storage timeout'));
          }, 5000);
          pendingStorage[requestId] = { resolve: resolve, reject: reject, timer: timer };
          var ack = post({ type: 'storage.set', requestId: requestId, key: String(key), value: String(value) });
          if (!ack.ok) {
            clearTimeout(timer);
            delete pendingStorage[requestId];
            reject(new Error(ack.error ? ack.error.message : 'storage failed'));
          }
        });
      }
    },

    document: {
      open: function (options) {
        options = options || {};
        return requestDocument({
          type: 'document.open',
          requestId: documentSeq++,
          mimeTypes: options.mimeTypes
        }, options.timeoutMs);
      },
      save: function (text, options) {
        options = options || {};
        return requestDocument({
          type: 'document.save',
          requestId: documentSeq++,
          text: String(text == null ? '' : text),
          suggestedName: options.suggestedName || 'w2in-document.json',
          mimeType: options.mimeType || 'application/json'
        }, options.timeoutMs);
      }
    },

    haptic: {
      play: function (effect) {
        return post({ type: 'haptic.pulse', effect: String(effect || 'tap') });
      }
    },

    clipboard: {
      write: function (text) {
        return post({ type: 'clipboard.write', text: String(text == null ? '' : text) });
      }
    },

    share: {
      text: function (text, subject) {
        var message = { type: 'share.text', text: String(text == null ? '' : text) };
        if (subject != null) message.subject = String(subject);
        return post(message);
      }
    },

    get ready() { return ready; },
    get session() { return session; },
    get display() { return display; },
    get transport() { return transport; },
    get viewport() { return viewport; },
    get permissions() { return permissions.slice(); },
    get capabilities() { return capabilities.slice(); },
    get heldModifiers() { return Object.keys(heldMods).map(Number); },

    hasPermission: function (id) { return permissions.indexOf(String(id)) >= 0; },

    whenReady: function () {
      return new Promise(function (resolve) {
        if (ready) resolve(session);
        else on('ready', resolve);
      });
    },

    _native: function (raw) {
      var message;
      try {
        message = typeof raw === 'string' ? JSON.parse(raw) : raw;
      } catch (_) {
        return;
      }
      if (!message || typeof message.type !== 'string') return;
      var type = message.type;

      if (type === 'session.ready') {
        ready = true;
        session = message;
        viewport = message.viewport || viewport;
        transport = message.transport ? message.transport.state : transport;
        permissions = (message.permissions || []).slice();
        capabilities = (message.capabilities || []).slice();
        if (message.display) display = message.display;
        emit('ready', message);
        emit('session', message);
        emit('permissions', { permissions: permissions.slice(), revoked: [] });
        emit('capabilities', capabilities.slice());
        return;
      }
      if (type === 'permissions.changed') {
        permissions = (message.permissions || []).slice();
        emit('permissions', message);
        return;
      }
      if (type === 'display.config') {
        display = message;
        emit('config', message);
        return;
      }
      if (type === 'transport.state') {
        transport = message.state;
        emit('transport', message);
        return;
      }
      if (type === 'viewport.changed') {
        viewport = message;
        emit('viewport', message);
        return;
      }
      if (type === 'input.released') {
        heldMods = Object.create(null);
        emit('released', message);
        return;
      }
      if (type === 'storage.value' || type === 'storage.ack') {
        var requestId = message.requestId;
        var pending = pendingStorage[requestId];
        if (pending) {
          clearTimeout(pending.timer);
          delete pendingStorage[requestId];
          if (type === 'storage.ack' && message.ok === false) pending.reject(new Error('storage full'));
          else pending.resolve(type === 'storage.value' ? message.value : true);
        }
        emit('storage', message);
        return;
      }
      if (type === 'document.result') {
        var pendingDocument = pendingDocuments[message.requestId];
        if (pendingDocument) {
          clearTimeout(pendingDocument.timer);
          delete pendingDocuments[message.requestId];
          if (message.ok) pendingDocument.resolve(message);
          else pendingDocument.reject(new Error(
            message.cancelled ? 'cancelled' : (message.error || 'document request failed')
          ));
        }
        emit('document', message);
        return;
      }
      if (type === 'error') {
        if (message.requestId != null && pendingStorage[message.requestId]) {
          var failed = pendingStorage[message.requestId];
          clearTimeout(failed.timer);
          delete pendingStorage[message.requestId];
          failed.reject(new Error(message.message || message.code));
        }
        if (message.requestId != null && pendingDocuments[message.requestId]) {
          var failedDocument = pendingDocuments[message.requestId];
          clearTimeout(failedDocument.timer);
          delete pendingDocuments[message.requestId];
          failedDocument.reject(new Error(message.message || message.code));
        }
        emit('error', message);
        return;
      }
      emit(type, message);
    }
  };

  global.W2IN = api;

  function hello() {
    if (ready) return;
    post({
      type: 'client.hello',
      protocolVersion: 1,
      // Client features, not permission grants. The manifest declares permissions.
      capabilities: [
        'text.unicode', 'pointer.relative', 'wheel.axis',
        'display.touch', 'storage.kv', 'storage.document',
        'feedback.haptic', 'clipboard.write', 'system.share',
        'session.disconnect'
      ]
    });
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', hello);
  } else {
    hello();
  }

  global.addEventListener('blur', function () {
    if (ready) api.releaseAll();
  });
})(window);
