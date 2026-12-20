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
import dev.swingrdp.w2in.extensions.SWingExtensionApprovalPreferences
import dev.swingrdp.w2in.extensions.SWingExtensionApprovals
import dev.swingrdp.w2in.extensions.SWingExtensionEvidence
import dev.swingrdp.w2in.extensions.SWingExtensionManifest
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

        val model = PackageInfo.forInstalled(
            target,
            approvals.approved(target),
            store.isCurrent(target),
        )
        addView(packageInfoContent(model))
        addView(action(getString(R.string.ux_change_permissions), alt = true) { showPermissions(target) })
        extensionSection(target)

        heading(R.string.ux_versions)
        addView(hint(getString(R.string.ux_versions_hint)))
        for (version in store.versionsOf(target)) {
            addView(versionRow(version))
        }

        heading(R.string.ux_management)
        info(getString(R.string.ux_version_count), store.versionsOf(target).size.toString())
        info(getString(R.string.ux_saved_data),
            if (hasStorage(target)) getString(R.string.ux_saved_data_present)
            else getString(R.string.ux_saved_data_absent))
        addView(action(getString(R.string.ux_update_from_file)) { startImport() })
        addView(action(getString(R.string.ux_saved_data), alt = true) { showStorage(target) })
        addView(action(getString(R.string.ux_delete_input), alt = true) { confirmDelete(target) })
    }

    private fun language(): String =
        if (resources.configuration.locales[0].language == "ja") "ja" else "en"

    private fun text(key: String): String = PackagePresentationStrings.get(key, language()) ?: key

    /** Shared information body for the detail screen and the import confirmation. */
    private fun packageInfoContent(model: PackageInfoModel): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        model.sections.forEach { addView(sectionView(it)) }
        addView(this@InputManagerActivity.sectionHeading(text("info_permissions")))
        if (model.permissions.isEmpty()) {
            addView(hint(text("no_permissions")))
        } else {
            model.permissions.forEach { addView(permissionInfoRow(it)) }
        }
        model.riskKeys.forEach { addView(riskView(it)) }
    }

    private fun sectionView(section: InfoSection): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(this@InputManagerActivity.sectionHeading(text(section.titleKey)))
        section.rows.forEach { addView(rowView(it)) }
    }

    private fun rowView(row: InfoRow): View {
        val value = row.value ?: row.valueKey?.let { text(it) } ?: "-"
        val detail = row.detail?.let { " ($it)" }.orEmpty()
        val color = when (row.trust) {
            InfoTrust.SELF_ASSERTED -> R.color.text_muted
            InfoTrust.RUNTIME_VERIFIED -> R.color.accent
            InfoTrust.STATUS -> R.color.text_primary
        }
        return info(text(row.labelKey), value + detail, color)
    }

    @android.annotation.SuppressLint("SetTextI18n")
    private fun permissionInfoRow(row: PermissionRow): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, 0)
        addView(TextView(this@InputManagerActivity).apply {
            text = PermissionText.label(row.permission, language()) + " [" +
                text(if (row.required) "permission_required" else "permission_optional") + "]"
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(getColor(R.color.text_strong))
        })
        addView(TextView(this@InputManagerActivity).apply {
            text = PermissionText.description(row.permission, language())
            textSize = 11f
            setTextColor(getColor(R.color.text_muted))
        })
        addView(TextView(this@InputManagerActivity).apply {
            val supported = row.permission.wire in dev.w2in.core.Capabilities.native
            text = text("permission_state") + ": " +
                text(if (row.approved) "permission_granted" else "permission_not_granted") +
                " · " + text(if (supported) "permission_supported" else "permission_unsupported")
            textSize = 11f
            setTextColor(getColor(if (row.approved) R.color.success else R.color.error))
        })
        addView(TextView(this@InputManagerActivity).apply {
            text = text("permission_reason") + ": " +
                row.reason.ifBlank { text("reason_missing") }
            textSize = 11f
            setTextColor(getColor(R.color.text_muted))
        })
    }

    private fun riskView(key: String): View = TextView(this).apply {
        text = text(key)
        textSize = 12f
        setTextColor(getColor(if (key == "risk_input") R.color.error else R.color.text_muted))
        setPadding(dp(4), dp(6), dp(4), 0)
    }

    private fun extensionApprovals() = SWingExtensionApprovals(
        SWingExtensionApprovalPreferences.from(this),
    )

    private fun extensionDeclaration(target: W2inPackageStore.Installed): SWingExtensionManifest? =
        try {
            SWingExtensionManifest.read(target.directory)
        } catch (_: Exception) {
            null
        }

    private fun extensionPermissionLabel(id: String): String = when (id) {
        SWingExtensionManifest.ZOOM_PERMISSION -> getString(R.string.ux_extension_zoom_permission)
        SWingExtensionManifest.MENU_OPEN_PERMISSION -> getString(R.string.ux_extension_menu_permission)
        else -> id
    }

    private fun LinearLayout.extensionSection(target: W2inPackageStore.Installed) {
        val declaration = extensionDeclaration(target) ?: return
        val approvals = extensionApprovals()
        val evidence = SWingExtensionEvidence.verify(target)
        val eligible = evidence.valid
        val approved = if (eligible) approvals.approved(target, declaration) else emptySet()
        addView(this@InputManagerActivity.sectionHeading(getString(R.string.ux_extension_permissions)))
        info(getString(R.string.ux_extension_api_version), declaration.apiVersion)
        info(getString(R.string.ux_extension_declaration_sha), declaration.declarationSha256)
        if (!eligible) {
            addView(hint(getString(R.string.ux_extension_required_integrity)))
            addView(hint(getString(R.string.ux_extension_disabled, evidence.reason ?: "unknown")))
        }
        for (request in declaration.permissions) {
            info(
                extensionPermissionLabel(request.id),
                getString(if (request.id in approved) R.string.ux_extension_granted else R.string.ux_extension_not_granted) +
                    " · " + getString(
                        if (request.required) R.string.ux_extension_required
                        else R.string.ux_extension_optional,
                    ),
            )
            if (request.reason.isNotEmpty()) {
                addView(hint(getString(R.string.ux_extension_reason, request.reason)))
            }
        }
        if (eligible) {
            addView(action(getString(R.string.ux_extension_change), alt = true) {
                showExtensionPermissions(target, declaration)
            })
        }
    }

    private fun showExtensionPermissions(
        target: W2inPackageStore.Installed,
        declaration: SWingExtensionManifest,
    ) {
        val requests = declaration.permissions
        if (requests.isEmpty()) return
        val approvals = extensionApprovals()
        val current = approvals.approved(target, declaration)
        val labels = requests.map {
            extensionPermissionLabel(it.id) + " (" + getString(
                if (it.required) R.string.ux_extension_required else R.string.ux_extension_optional,
            ) + ")"
        }.toTypedArray()
        val checked = requests.map { it.id in current }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_extension_permissions)
            .setMultiChoiceItems(labels, checked) { _, index, value -> checked[index] = value }
            .setPositiveButton(R.string.ux_apply) { _, _ ->
                val selected = requests.filterIndexed { index, _ -> checked[index] }.map { it.id }.toSet()
                if (approvals.set(target, declaration, selected)) {
                    toast(getString(R.string.ux_extension_updated))
                    render()
                } else {
                    toast(getString(R.string.ux_certificate_save_error))
                }
            }
            .setNegativeButton(R.string.ux_cancel, null)
            .show()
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

    private fun info(
        label: String,
        value: String,
        colorRes: Int = R.color.text_primary,
    ): View =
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
                setTextColor(getColor(colorRes))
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
            PermissionText.label(it.permission, language()) +
                " (" + text(if (it.required) "permission_required" else "permission_optional") + ")" +
                if (it.reason.isNotEmpty()) " · " + it.reason else ""
        }.toTypedArray()
        val checked = requests.map { it.permission in approved }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle(text("info_permissions") + ": " + installed.identity.name)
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
                extensionApprovals().revokeAll(version)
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
        extensionApprovals().revokeAll(installed)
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
        val priorApproved = prepared.target
            ?.takeIf { assessment.inheritsApprovals }
            ?.let { approvals.approved(it) }
            ?: emptySet()
        val model = PackageInfo.forPrepared(
            prepared,
            priorApproved,
            updateLabel(assessment.mode),
        )
        val assessmentText = buildString {
            prepared.target?.let {
                append(getString(R.string.ux_import_current, it.identity.version)).append('\n')
            }
            append(getString(R.string.ux_import_assessment, updateLabel(assessment.mode))).append('\n')
            if (assessment.trust != PackageTrustRelation.SAME_SIGNER) {
                append(getString(R.string.ux_import_trust, trustLabel(assessment.trust))).append('\n')
                append(getString(R.string.ux_import_trust_warning)).append('\n')
            } else if (assessment.keepsStorageNamespace) {
                append(getString(R.string.ux_import_storage_kept)).append('\n')
            }
            if (assessment.addedPermissions.isNotEmpty()) {
                val names = assessment.addedPermissions.joinToString {
                    dev.w2in.core.W2inPermission.fromWire(it)
                        ?.let { permission -> PermissionText.label(permission, language()) }
                        ?: it
                }
                append(getString(R.string.ux_import_new_permissions, names)).append('\n')
            }
            if (assessment.permissionChanges.any { it.kind.name == "NOW_REQUIRED" }) {
                append(getString(R.string.ux_import_now_required)).append('\n')
            }
            if (assessment.mode == PackageUpdateMode.DOWNGRADE) {
                append(getString(R.string.ux_import_downgrade)).append('\n')
            }
            append('\n').append(getString(R.string.ux_import_not_run))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(4))
            addView(packageInfoContent(model))
            addView(TextView(this@InputManagerActivity).apply {
                text = assessmentText
                textSize = 12f
                setTextColor(getColor(R.color.text_muted))
                setPadding(0, dp(12), 0, 0)
            })
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.ux_import_title)
            .setView(ScrollView(this).apply { addView(content) })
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
        previous?.let { extensionApprovals().revokeAll(it) }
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
