package com.aroet.ikroguard.util

import android.content.Context
import android.text.InputType
import android.widget.EditText
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.security.MessageDigest

/** The app's own PIN, separate from the phone's screen lock. Only its hash is stored. */
object AppPin {
    fun hash(pin: String): String = MessageDigest.getInstance("SHA-256")
        .digest("ikroguard:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    fun ask(context: Context, title: Int, onResult: (String?) -> Unit) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ -> onResult(input.text.toString()) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> onResult(null) }
            .setOnCancelListener { onResult(null) }
            .show()
    }
}
