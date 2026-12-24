package com.vaultx.app.passwords

import android.app.assist.AssistStructure
import android.content.pm.PackageManager
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.vaultx.app.VaultXApplication

/**
 * Android AutofillService for supported login forms.
 * - Only serves matching logins when the encrypted VAULTX password vault is actively unlocked.
 * - Only trusts `ViewNode.webDomain` for independently verified browser signing certificates;
 *   all other apps/embedded WebViews fail closed to exact Android package-name matching.
 * - Never logs field values, usernames, or passwords.
 */
class VaultXAutofillService : AutofillService() {

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        if (cancellationSignal.isCanceled) return
        val context = request.fillContexts.lastOrNull() ?: run {
            callback.onSuccess(null)
            return
        }
        val structure = context.structure
        val fields = parseLoginFields(structure)
        if (fields.usernameId == null && fields.passwordId == null) {
            callback.onSuccess(null)
            return
        }

        val app = application as? VaultXApplication ?: run {
            callback.onSuccess(null)
            return
        }
        val settings = app.preferences.settings.value
        val requiresSession = settings.appLockEnabled || settings.passwordsLockEnabled
        if (requiresSession && !app.authSession.isSessionValid(settings.lockTimeoutSeconds)) {
            callback.onSuccess(null)
            return
        }

        val callingPackage = structure.activityComponent?.packageName.orEmpty()
        val callerCertDigests = readPackageSigningCertSha256s(callingPackage)
        val resolved = AutofillBrowserVerifier.resolveTarget(
            callingPackage = callingPackage,
            signingCertSha256Hexes = callerCertDigests,
            scopedWebDomain = fields.scopedWebDomain
        ) ?: run {
            callback.onSuccess(null)
            return
        }
        val (target, isWebDomain) = resolved
        if (cancellationSignal.isCanceled) return

        val matches = app.passwordVault.findMatchingLoginsForAutofill(target, isWebDomain = isWebDomain)
        if (matches.isEmpty()) {
            callback.onSuccess(null)
            return
        }

        val responseBuilder = FillResponse.Builder()
        var added = 0
        for (entry in matches.take(5)) {
            val accountLabel = entry.username.ifBlank { entry.email }
            val subtitle = if (accountLabel.isNotBlank()) "$accountLabel · $target" else target
            val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_2).apply {
                setTextViewText(android.R.id.text1, entry.title)
                setTextViewText(android.R.id.text2, subtitle)
            }
            @Suppress("DEPRECATION")
            val datasetBuilder = Dataset.Builder(presentation)
            var hasValue = false
            fields.usernameId?.let { uid ->
                if (accountLabel.isNotEmpty()) {
                    datasetBuilder.setValue(uid, AutofillValue.forText(accountLabel))
                    hasValue = true
                }
            }
            fields.passwordId?.let { pid ->
                if (entry.password.isNotEmpty()) {
                    datasetBuilder.setValue(pid, AutofillValue.forText(entry.password))
                    hasValue = true
                }
            }
            if (hasValue) {
                responseBuilder.addDataset(datasetBuilder.build())
                added++
            }
        }
        callback.onSuccess(if (added > 0) responseBuilder.build() else null)
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        // Explicit in-app save keeps users in full control of encrypted storage and avoids silent saves.
        callback.onSuccess()
    }

    private fun readPackageSigningCertSha256s(packageName: String): List<String> {
        if (packageName.isBlank()) return emptyList()
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = packageManager.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val signingInfo = info.signingInfo ?: return@runCatching emptyList()
                val certs = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    // Use ONLY the current active signing certificate (last in rotation history).
                    signingInfo.signingCertificateHistory?.lastOrNull()?.let { arrayOf(it) }
                }
                certs?.map { AutofillBrowserVerifier.sha256Hex(it.toByteArray()) }.orEmpty()
            } else {
                @Suppress("DEPRECATION")
                val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.map { AutofillBrowserVerifier.sha256Hex(it.toByteArray()) }.orEmpty()
            }
        }.getOrDefault(emptyList())
    }

    private data class LoginFields(
        var usernameId: AutofillId? = null,
        var passwordId: AutofillId? = null,
        var passwordWebDomain: String? = null,
        var usernameWebDomain: String? = null
    ) {
        /** Prefers the password field's own ancestor webDomain over unrelated windows/nodes. */
        val scopedWebDomain: String?
            get() = passwordWebDomain ?: usernameWebDomain
    }

    private fun parseLoginFields(structure: AssistStructure): LoginFields {
        val out = LoginFields()
        for (i in 0 until structure.windowNodeCount) {
            walk(structure.getWindowNodeAt(i).rootViewNode, ancestorWebDomain = null, out = out)
        }
        return out
    }

    private fun walk(
        node: AssistStructure.ViewNode,
        ancestorWebDomain: String?,
        out: LoginFields
    ) {
        val currentDomain = node.webDomain?.takeIf { it.isNotBlank() } ?: ancestorWebDomain
        val hints = node.autofillHints?.map { it.lowercase() }.orEmpty()
        val idEntry = node.idEntry?.lowercase().orEmpty()
        val hintText = node.hint?.lowercase().orEmpty()
        val inputType = node.inputType
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val inputVariation = inputType and InputType.TYPE_MASK_VARIATION
        val isPasswordInput =
            (inputClass == InputType.TYPE_CLASS_TEXT && inputVariation in setOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) || (inputClass == InputType.TYPE_CLASS_NUMBER &&
                inputVariation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)

        when {
            out.passwordId == null && (
                hints.any { "password" in it } ||
                    isPasswordInput ||
                    "password" in idEntry ||
                    "password" in hintText
                ) -> {
                out.passwordId = node.autofillId
                out.passwordWebDomain = currentDomain
            }
            out.usernameId == null && (
                hints.any { "username" in it || "email" in it } ||
                    "username" in idEntry || "email" in idEntry ||
                    "username" in hintText || "email" in hintText
                ) -> {
                out.usernameId = node.autofillId
                out.usernameWebDomain = currentDomain
            }
        }
        for (i in 0 until node.childCount) {
            walk(node.getChildAt(i), currentDomain, out)
        }
    }
}
