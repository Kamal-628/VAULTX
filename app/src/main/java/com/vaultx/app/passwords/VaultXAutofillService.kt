package com.vaultx.app.passwords

import android.app.assist.AssistStructure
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
 * Only serves matching logins when the encrypted VAULTX password vault is actively unlocked in memory.
 * Never logs field values, usernames, or passwords.
 */
class VaultXAutofillService : AutofillService() {

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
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
        val target = fields.webDomain ?: structure.activityComponent?.packageName.orEmpty()
        val matches = app.passwordVault.findMatchingLoginsForAutofill(target)
        if (matches.isEmpty()) {
            callback.onSuccess(null)
            return
        }

        val responseBuilder = FillResponse.Builder()
        var added = 0
        for (entry in matches.take(5)) {
            val presentation = RemoteViews(packageName, android.R.layout.simple_list_item_2).apply {
                setTextViewText(android.R.id.text1, entry.title)
                setTextViewText(android.R.id.text2, entry.username.ifBlank { entry.email })
            }
            @Suppress("DEPRECATION")
            val datasetBuilder = Dataset.Builder(presentation)
            var hasValue = false
            fields.usernameId?.let { uid ->
                val userValue = entry.username.ifBlank { entry.email }
                if (userValue.isNotEmpty()) {
                    datasetBuilder.setValue(uid, AutofillValue.forText(userValue))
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

    private data class LoginFields(
        var usernameId: AutofillId? = null,
        var passwordId: AutofillId? = null,
        var webDomain: String? = null
    )

    private fun parseLoginFields(structure: AssistStructure): LoginFields {
        val out = LoginFields()
        for (i in 0 until structure.windowNodeCount) {
            walk(structure.getWindowNodeAt(i).rootViewNode, out)
        }
        return out
    }

    private fun walk(node: AssistStructure.ViewNode, out: LoginFields) {
        if (out.webDomain == null && !node.webDomain.isNullOrBlank()) {
            out.webDomain = node.webDomain
        }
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
                ) -> out.passwordId = node.autofillId
            out.usernameId == null && (
                hints.any { "username" in it || "email" in it } ||
                    "username" in idEntry || "email" in idEntry ||
                    "username" in hintText || "email" in hintText
                ) -> out.usernameId = node.autofillId
        }
        for (i in 0 until node.childCount) {
            walk(node.getChildAt(i), out)
        }
    }
}
