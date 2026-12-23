package com.omgodse.notally.security

import android.content.DialogInterface
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.omgodse.notally.R
import com.omgodse.notally.room.NotebookFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Único punto de acceso a carpetas protegidas: biometría si está activada y, si no,
 * contraseña con el mismo límite de intentos que el PIN.
 */
object FolderAccess {
    fun key(folderId: Long) = "folder:$folderId"

    fun request(activity: FragmentActivity, folder: NotebookFolder,
                onCancel: () -> Unit = {}, onVerified: () -> Unit) {
        if (folder.passwordHash.isBlank()) {
            onVerified()
            return
        }
        if (BiometricSecurity.isEnabled(activity, key(folder.id))) {
            BiometricSecurity.authenticate(activity, folder.name, onVerified,
                onFallback = { askPassword(activity, folder, onCancel, onVerified) })
        } else askPassword(activity, folder, onCancel, onVerified)
    }

    private fun askPassword(activity: FragmentActivity, folder: NotebookFolder,
                            onCancel: () -> Unit, onVerified: () -> Unit) {
        val key = key(folder.id)
        val (field, input) = field(activity, R.string.notebook_password, password = true)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(folder.name)
            .setView(wrap(activity, field))
            .setNegativeButton(R.string.cancel) { _, _ -> onCancel() }
            .setPositiveButton(R.string.continue_, null).create()
        dialog.setOnCancelListener { onCancel() }
        dialog.setOnShowListener {
            val positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
            fun showLockout() {
                activity.lifecycleScope.launch {
                    while (dialog.isShowing) {
                        val seconds = PinSecurity.remainingLockout(activity, key)
                        positive.isEnabled = seconds <= 0L
                        if (seconds <= 0L) {
                            field.error = null
                            return@launch
                        }
                        field.error = activity.getString(R.string.notas_lockout_countdown, seconds)
                        delay(500L)
                    }
                }
            }
            if (PinSecurity.remainingLockout(activity, key) > 0L) showLockout()
            positive.setOnClickListener {
                val secret = input.text?.toString().orEmpty().toCharArray()
                if (secret.isEmpty()) {
                    field.error = activity.getString(R.string.notebook_wrong_password)
                    return@setOnClickListener
                }
                positive.isEnabled = false
                activity.lifecycleScope.launch {
                    val valid = withContext(Dispatchers.Default) {
                        try { NotebookPassword.verify(secret, folder.passwordHash) }
                        finally { secret.fill('\u0000') }
                    }
                    positive.isEnabled = true
                    if (valid) {
                        PinSecurity.clearFailures(activity, key)
                        input.text?.clear()
                        dialog.dismiss()
                        onVerified()
                    } else {
                        PinSecurity.registerFailure(activity, key)
                        if (PinSecurity.remainingLockout(activity, key) > 0L) showLockout()
                        else field.error = activity.getString(R.string.notebook_wrong_password)
                    }
                }
            }
        }
        dialog.show()
    }

    /** Campo de texto delineado, igual en todos los diálogos de la app. */
    fun field(activity: FragmentActivity, hint: Int, password: Boolean = false):
        Pair<TextInputLayout, TextInputEditText> {
        val density = activity.resources.displayMetrics.density
        val layout = TextInputLayout(activity, null,
            com.google.android.material.R.attr.textInputStyle).apply {
            this.hint = activity.getString(hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            val radius = 14f * density
            setBoxCornerRadii(radius, radius, radius, radius)
            if (password) endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        }
        val input = TextInputEditText(layout.context).apply {
            isSingleLine = true
            inputType = if (password) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        layout.addView(input, LinearLayout.LayoutParams(-1, -2))
        return layout to input
    }

    fun wrap(activity: FragmentActivity, vararg fields: View): View {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(6))
            fields.forEach { addView(it, LinearLayout.LayoutParams(-1, -2)) }
        }
    }
}
