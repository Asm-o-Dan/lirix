package com.lirix.app.platform

import android.util.Log
import com.lirix.app.diagnostics.DiagnosticLevel
import com.lirix.app.diagnostics.DiagnosticLog

actual fun logDebug(tag: String, message: String) {
    Log.d(tag, message)
}

actual fun logInfo(tag: String, message: String) {
    Log.i(tag, message)
}

actual fun logWarn(tag: String, message: String) {
    Log.w(tag, message)
    DiagnosticLog.record(DiagnosticLevel.WARN, tag, message)
}

actual fun logError(tag: String, message: String, throwable: Throwable?) {
    if (throwable != null) {
        Log.e(tag, message, throwable)
    } else {
        Log.e(tag, message)
    }
    DiagnosticLog.record(DiagnosticLevel.ERROR, tag, message, throwable)
}
