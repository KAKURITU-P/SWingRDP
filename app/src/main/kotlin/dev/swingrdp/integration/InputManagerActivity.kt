// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.swingrdp.app.R
import dev.swingrdp.w2in.W2inApprovals
import dev.swingrdp.w2in.W2inPackageStorage
import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.PackageReader
import dev.w2in.core.PackageTrustRelation
import dev.w2in.core.PackageUpdateMode
import dev.w2in.core.W2in
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Dedicated W2IN Input management. It never runs a package and never starts
 * input delivery; running stays in the session Input pane.
 *
 * The visual language follows WingRDP: square 1dp-bordered rows, the shared
 * color palette and plain section headings. Management functions follow the
 * W2IN reference store: versions, rollback, permissions, saved data, import.
 */
class InputManagerActivity : Activity() {
    private val store by lazy { W2inPackageStore(this) }
    private val approvals by lazy { W2inApprovals(this) }
    private var selected: W2inPackageStore.Installed? = null
    private var recovered = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(DisplayUi.wrap(newBase))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        recoverOnce()
        render()
        if (intent.getBooleanExtra(EXTRA_IMPORT, false)) startImport()
    }

    override fun onResume() {
        super.onResume()
        recoverOnce()
        render()
    }

    /** Recovers an interrupted update before the package list is read. */
    private fun recoverOnce() {
        if (recovered) return
        recovered = true
        val recovery = store.recover()
        if (recovery.rolledBack.isNotEmpty() || recovery.completed.isNotEmpty()) {
            toast(getString(R.string.ux_recovered))
        }
    }

    @Deprecated("Back leaves the package detail before the activity")
    override fun onBackPressed() {
        if (selected != null) {
            selected = null
            render()
            return
        }
        super.onBackPressed()
    }

    // ---- screens ----

    private fun render() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.app_bg))
        }
        val target = selected
        if (target == null) {
            root.addView(header(getString(R.string.ux_input_management), add = true))
            root.addView(
                ScrollView(this).apply { addView(listContent()) },
                LinearLayout.LayoutParams(-1, 0, 1f),
            )
        } else {
            root.addView(detailHeader(target))
            root.addView(
                ScrollView(this).apply { addView(detailContent(target)) },
                LinearLayout.LayoutParams(-1, 0, 1f),
            )
        }
        setContentView(root)
    }

    private fun header(value: String, add: Boolean = false): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(4))
            addView(TextView(this@InputManagerActivity).apply {
                text = value
                textSize = 20f
                setTextColor(getColor(R.color.text_strong))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (add) {
                addView(action(getString(R.string.ux_input_add), alt = true) { startImport() },
                    LinearLayout.LayoutParams(dp(112), dp(44)))
            }
        }

    private fun detailHeader(target: W2inPackageStore.Installed): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
            addView(action(getString(R.string.ux_back), alt = true) {
                selected = null
                render()
            }, LinearLayout.LayoutParams(dp(104), dp(44)))
            addView(LinearLayout(this@InputManagerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, 0)
                addView(packageIcon(target), LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                    marginEnd = dp(12)
                })
                addView(LinearLayout(this@InputManagerActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@InputManagerActivity).apply {
                        text = target.identity.name
                        textSize = 18f
                        setTextColor(getColor(R.color.text_strong))
                    })
                    addView(TextView(this@InputManagerActivity).apply {
                        text = getString(R.string.ux_version_signature, target.identity.version, signatureSummary(target))
                        textSize = 12f
                        setTextColor(getColor(R.color.text_muted))
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }

    private fun listContent(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(16))
        addView(hint(getString(R.string.ux_input_runs_elsewhere)))
        val packages = store.list()
        if (packages.isEmpty()) {
            addView(hint(getString(R.string.ux_no_inputs)))
            return@apply
        }
        for (installed in packages) addView(packageRow(installed))
    }

    private fun detailContent(target: W2inPackageStore.Installed): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(16))

        fun heading(id: Int) {
            addView(this@InputManagerActivity.sectionHeading(getString(id)))
        }

        heading(R.string.ux_package_information)
        info(getString(R.string.ux_package_id), target.identity.id)
        info(getString(R.string.ux_package_version), target.identity.version)
        info(getString(R.string.ux_publisher),
            target.identity.publisherName ?: getString(R.string.ux_publisher_unspecified))
        info(getString(R.string.ux_signature), signatureSummary(target))
        target.identity.signerKeySha256?.let { info(getString(R.string.ux_signer_key_sha256), it) }
        info(getString(R.string.ux_package_sha256), target.identity.packageSha256)
        info(getString(R.string.ux_version_state),
            if (store.isCurrent(target)) getString(R.string.ux_current)
            else getString(R.string.ux_retained))
        info(getString(R.string.ux_version_count), store.versionsOf(target).size.toString())
        info(getString(R.string.ux_saved_data),
            if (hasStorage(target)) getString(R.string.ux_saved_data_present)
            else getString(R.string.ux_saved_data_absent))

        heading(R.string.ux_permissions)
        val approved = approvals.approved(target)
        if (target.manifest.permissionRequests.isEmpty()) {
            addView(hint(getString(R.string.ux_no_permissions)))
        } else {
            for (request in target.manifest.permissionRequests) {
                addView(permissionRow(
                    request.permission.wire,
                    request.required,
                    request.reason,
                    request.permission in approved,
                ))
            }
        }
        addView(action(getString(R.string.ux_change_permissions), alt = true) { showPermissions(target) })

        heading(R.string.ux_versions)
        addView(hint(getString(R.string.ux_versions_hint)))
        for (version in store.versionsOf(target)) {
            addView(versionRow(version))
        }

        heading(R.string.ux_management)
        addView(action(getString(R.string.ux_update_from_file)) { startImport() })
        addView(action(getString(R.string.ux_saved_data), alt = true) { showStorage(target) })
        addView(action(getString(R.string.ux_delete_input), alt = true) { confirmDelete(target) })
    }

    // ---- rows ----

    private fun packageRow(installed: W2inPackageStore.Installed): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = box(R.color.surface, R.color.border_alt)
            addView(packageIcon(installed), LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                marginEnd = dp(10)
            })
            addView(LinearLayout(this@InputManagerActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@InputManagerActivity).apply {
                    text = getString(R.string.ux_identity_title, installed.identity.name, installed.identity.version)
                    textSize = 14f
                    setTextColor(getColor(R.color.text_primary))
                })
                addView(TextView(this@InputManagerActivity).apply {
                    text = if (store.isCurrent(installed)) {
                        getString(R.string.ux_package_summary_current,
                            installed.identity.id, signatureSummary(installed), getString(R.string.ux_current))
                    } else {
                        getString(R.string.ux_package_summary, installed.identity.id, signatureSummary(installed))
                    }
                    textSize = 11f
                    setTextColor(getColor(R.color.text_muted))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@InputManagerActivity).apply {
                text = "›"
                textSize = 20f
                setTextColor(getColor(R.color.text_muted))
            })
            setOnClickListener {
                selected = installed
                render()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
        }

    private fun permissionRow(wire: String, required: Boolean, reason: String, approved: Boolean): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = box(R.color.surface, R.color.border_alt)
            addView(TextView(this@InputManagerActivity).apply {
                text = if (approved) "✓" else "–"
                textSize = 16f
                setTextColor(getColor(if (approved) R.color.accent else R.color.text_muted))
                minimumWidth = dp(24)
            })
            addView(LinearLayout(this@InputManagerActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@InputManagerActivity).apply {
                    text = getString(
                        R.string.ux_permission_line,
                        wire,
                        getString(if (required) R.string.ux_required else R.string.ux_optional),
                    )
                    textSize = 13f
                    setTextColor(getColor(R.color.text_primary))
                })
                if (reason.isNotEmpty()) addView(TextView(this@InputManagerActivity).apply {
                    text = reason
                    textSize = 11f
                    setTextColor(getColor(R.color.text_muted))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
        }

    private fun versionRow(version: W2inPackageStore.Installed): View {
        val current = store.isCurrent(version)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = box(
                if (current) R.color.surface_alt else R.color.surface,
                if (current) R.color.accent else R.color.border_alt,
                if (current) 2 else 1,
            )
            addView(TextView(this@InputManagerActivity).apply {
                text = version.identity.version
                textSize = 14f
                setTextColor(getColor(R.color.text_primary))
                if (current) setTypeface(null, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@InputManagerActivity).apply {
                text = if (current) getString(R.string.ux_current) else getString(R.string.ux_switch)
                textSize = 12f
                setTextColor(getColor(if (current) R.color.accent else R.color.text_muted))
            })
            setOnClickListener {
                if (current) {
                    toast(getString(R.string.ux_current_version_toast))
                } else {
                    confirmRollback(version)
                }
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
        }
    }

    private fun info(label: String, value: String): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
            addView(TextView(this@InputManagerActivity).apply {
                text = label
                textSize = 12f
                setTextColor(getColor(R.color.label))
            })
            addView(TextView(this@InputManagerActivity).apply {
                text = value
                textSize = 13f
                setTextColor(getColor(R.color.text_primary))
                setTextIsSelectable(true)
            })
        }

    // ---- actions ----

    private fun showPermissions(installed: W2inPackageStore.Installed) {
        val requests = installed.manifest.permissionRequests
        if (requests.isEmpty()) {
            toast(getString(R.string.ux_no_permissions))
            return
        }
        val approved = approvals.approved(installed)
        val labels = requests.map {
            it.permission.wire + " (" + getString(if (it.required) R.string.ux_required else R.string.ux_optional) + ")" +
                if (it.reason.isNotEmpty()) " · " + it.reason else ""
        }.toTypedArray()
        val checked = requests.map { it.permission in approved }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_permission_approval)
            .setMultiChoiceItems(labels, checked) { _, index, value -> checked[index] = value }
            .setPositiveButton(R.string.ux_apply) { _, _ ->
                approvals.set(
                    installed,
                    requests.filterIndexed { index, _ -> checked[index] }.map { it.permission }.toSet(),
                )
                toast(getString(R.string.ux_permissions_updated))
                render()
            }
            .setNegativeButton(R.string.ux_cancel, null)
            .show()
    }

    private fun confirmRollback(version: W2inPackageStore.Installed) {
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_switch)
            .setMessage(getString(R.string.ux_rollback_question, version.identity.version))
            .setPositiveButton(R.string.ux_switch) { _, _ ->
                store.rollback(version)
                selected = version
                render()
            }
            .setNegativeButton(R.string.ux_cancel, null)
            .show()
    }

    private fun hasStorage(installed: W2inPackageStore.Installed): Boolean =
        W2inPackageStorage.hasData(
            this,
            installed.identity.id,
            installed.identity.signerKeySha256,
            installed.installId,
        )

    private fun showStorage(installed: W2inPackageStore.Installed) {
        val hasData = hasStorage(installed)
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_saved_data)
            .setMessage(if (hasData) R.string.ux_storage_present else R.string.ux_storage_absent)
            .setPositiveButton(if (hasData) R.string.ux_delete else R.string.ux_close) { _, _ ->
                if (!hasData) return@setPositiveButton
                AlertDialog.Builder(this)
                    .setTitle(R.string.ux_storage_delete_title)
                    .setMessage(R.string.ux_storage_delete_message)
                    .setPositiveButton(R.string.ux_delete) { _, _ ->
                        W2inPackageStorage.delete(
                            this,
                            installed.identity.id,
                            installed.identity.signerKeySha256,
                            installed.installId,
                        )
                        toast(getString(R.string.ux_storage_deleted))
                        render()
                    }
                    .setNegativeButton(R.string.ux_cancel, null)
                    .show()
            }
            .setNegativeButton(R.string.ux_cancel, null)
            .show()
    }

    private fun confirmDelete(installed: W2inPackageStore.Installed) {
        if (!store.isCurrent(installed)) {
            AlertDialog.Builder(this)
                .setTitle(R.string.ux_delete_retained_title)
                .setMessage(getString(R.string.ux_delete_retained_message,
                    installed.identity.name, installed.identity.version))
                .setPositiveButton(R.string.ux_delete) { _, _ ->
                    store.deleteVersion(installed)
                    selected = null
                    render()
                }
                .setNegativeButton(R.string.ux_cancel, null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_delete_input_title)
            .setMessage(getString(R.string.ux_delete_input_message, installed.identity.name))
            .setPositiveButton(R.string.ux_delete_input_only) { _, _ -> uninstall(installed, false) }
            .setNeutralButton(R.string.ux_delete_input_and_data) { _, _ -> uninstall(installed, true) }
            .setNegativeButton(R.string.ux_cancel, null)
            .show()
    }

    private fun uninstall(installed: W2inPackageStore.Installed, deleteStorage: Boolean) {
        if (deleteStorage) {
            W2inPackageStorage.delete(
                this,
                installed.identity.id,
                installed.identity.signerKeySha256,
                installed.installId,
            )
        }
        store.uninstall(installed)
        approvals.revokeAll(installed)
        selected = null
        render()
    }

    // ---- import ----

    private fun startImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        try {
            startActivityForResult(intent, REQUEST_IMPORT)
        } catch (_: Exception) {
            toast(getString(R.string.ux_file_picker_failed))
        }
    }

    @Deprecated("Import result for the Input manager")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_IMPORT) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) importPackage(uri)
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun importPackage(uri: Uri) {
        val bytes = try {
            readBounded(uri)
        } catch (error: Exception) {
            alert(getString(R.string.ux_import_cannot),
                error.message ?: getString(R.string.ux_import_read_failed))
            return
        }
        try {
            PackageReader.read(bytes)
        } catch (error: Exception) {
            alert(getString(R.string.ux_import_cannot), getString(R.string.ux_import_invalid, error.message))
            return
        }
        val prepared = try {
            store.prepare(bytes, "document:$uri")
        } catch (_: W2inPackageStore.AmbiguousTarget) {
            alert(getString(R.string.ux_import_cannot), getString(R.string.ux_import_ambiguous))
            return
        } catch (error: W2inPackageStore.AlreadyInstalled) {
            alert(getString(R.string.ux_import_already),
                getString(R.string.ux_import_already_message, error.installed.identity.version))
            return
        } catch (error: Exception) {
            alert(getString(R.string.ux_import_cannot),
                error.message ?: getString(R.string.ux_import_extract_failed))
            return
        }

        val assessment = prepared.assessment
        val message = buildString {
            append(prepared.next.identity.name).append(' ').append(prepared.next.identity.version)
            prepared.target?.let { append("\n").append(getString(R.string.ux_import_current, it.identity.version)) }
            append("\n").append(getString(R.string.ux_import_assessment, updateLabel(assessment.mode)))
            if (assessment.trust != PackageTrustRelation.SAME_SIGNER) {
                append("\n").append(getString(R.string.ux_import_trust, trustLabel(assessment.trust)))
                append("\n").append(getString(R.string.ux_import_trust_warning))
            } else if (assessment.keepsStorageNamespace) {
                append("\n").append(getString(R.string.ux_import_storage_kept))
            }
            if (assessment.addedPermissions.isNotEmpty()) {
                append("\n").append(getString(R.string.ux_import_new_permissions,
                    assessment.addedPermissions.joinToString()))
            }
            if (assessment.permissionChanges.any { it.kind.name == "NOW_REQUIRED" }) {
                append("\n").append(getString(R.string.ux_import_now_required))
            }
            if (assessment.mode == PackageUpdateMode.DOWNGRADE) {
                append("\n").append(getString(R.string.ux_import_downgrade))
            }
            append("\n\n").append(getString(R.string.ux_import_not_run))
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_import_title)
            .setMessage(message)
            .setPositiveButton(R.string.ux_import_install) { _, _ -> commitPrepared(prepared) }
            .setNegativeButton(R.string.ux_cancel) { _, _ -> store.discard(prepared) }
            .setOnCancelListener { store.discard(prepared) }
            .show()
    }

    private fun commitPrepared(prepared: W2inPackageStore.Prepared) {
        val installed = try {
            store.commit(prepared)
        } catch (error: Exception) {
            store.discard(prepared)
            alert(getString(R.string.ux_import_failed),
                error.message ?: getString(R.string.ux_import_failed_message))
            return
        }
        selected = installed
        render()
        val previous = prepared.target
        if (prepared.assessment.requiresDataMigrationDecision && previous != null &&
            W2inPackageStorage.hasData(
                this,
                previous.identity.id,
                previous.identity.signerKeySha256,
                previous.installId,
            )
        ) {
            AlertDialog.Builder(this)
                .setTitle(R.string.ux_storage_migration)
                .setMessage(R.string.ux_storage_migration_message)
                .setPositiveButton(R.string.ux_migrate) { _, _ ->
                    try {
                        val count = W2inPackageStorage.copyInto(
                            this,
                            previous.identity.id,
                            previous.identity.signerKeySha256,
                            previous.installId,
                            installed.identity.id,
                            installed.identity.signerKeySha256,
                            installed.installId,
                        )
                        toast(getString(R.string.ux_migrated, count))
                        render()
                    } catch (error: Exception) {
                        alert(getString(R.string.ux_migration_failed),
                            error.message ?: getString(R.string.ux_migration_failed_message))
                    }
                }
                .setNegativeButton(R.string.ux_do_not_migrate, null)
                .show()
        }
    }

    private fun updateLabel(mode: PackageUpdateMode): String = getString(
        when (mode) {
            PackageUpdateMode.INSTALL -> R.string.ux_update_install
            PackageUpdateMode.UPDATE -> R.string.ux_update_update
            PackageUpdateMode.REINSTALL -> R.string.ux_update_reinstall
            PackageUpdateMode.DOWNGRADE -> R.string.ux_update_downgrade
            PackageUpdateMode.TRUST_CHANGE -> R.string.ux_update_trust_change
        },
    )

    private fun trustLabel(relation: PackageTrustRelation): String = getString(
        when (relation) {
            PackageTrustRelation.SAME_SIGNER -> R.string.ux_trust_same
            PackageTrustRelation.SIGNER_CHANGED -> R.string.ux_trust_signer_changed
            PackageTrustRelation.SIGNATURE_REMOVED -> R.string.ux_trust_signature_removed
            PackageTrustRelation.SIGNATURE_ADDED -> R.string.ux_trust_signature_added
            PackageTrustRelation.UNSIGNED_TO_UNSIGNED -> R.string.ux_trust_unsigned_same
            PackageTrustRelation.UNSIGNED_INSTALL_CHANGED -> R.string.ux_trust_unsigned_changed
        },
    )

    private fun signatureSummary(installed: W2inPackageStore.Installed): String = when {
        installed.identity.signatureVerified -> getString(
            R.string.ux_signature_verified,
            installed.identity.signerKeyId ?: getString(R.string.ux_key_id_unknown),
        )
        installed.signature.present -> getString(R.string.ux_signature_unverified)
        else -> getString(R.string.ux_signature_none)
    }

    // ---- helpers ----

    private fun packageIcon(installed: W2inPackageStore.Installed): View {
        val bitmap = installed.iconFile?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        return if (bitmap != null) {
            ImageView(this).apply {
                setImageDrawable(BitmapDrawable(resources, bitmap))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        } else {
            TextView(this).apply {
                text = "W"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.text_primary))
                background = box(R.color.surface_alt, R.color.border_alt)
            }
        }
    }

    private fun readBounded(uri: Uri): ByteArray {
        val input = contentResolver.openInputStream(uri) ?: throw IOException("unreadable")
        return input.use {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                total += read
                if (total > W2in.MAX_PACKAGE_BYTES) throw IOException(getString(R.string.ux_file_too_large))
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun action(label: String, primary: Boolean = false, alt: Boolean = false, run: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(getColor(if (primary) R.color.on_accent else R.color.button_text))
            background = box(
                when {
                    primary -> R.color.accent
                    alt -> R.color.button_alt
                    else -> R.color.button
                },
                R.color.border_alt,
            )
            minimumHeight = dp(48)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { run() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
        }

    private fun hint(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(getColor(R.color.text_hint))
        setPadding(dp(4), dp(8), dp(4), dp(8))
    }

    private fun alert(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_IMPORT = 4091
        private const val EXTRA_IMPORT = "import"

        fun intent(context: Context, import: Boolean = false): Intent =
            Intent(context, InputManagerActivity::class.java).putExtra(EXTRA_IMPORT, import)
    }
}
