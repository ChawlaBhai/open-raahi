package app.raahi.core

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A small log file that survives, since the system log is overwritten within minutes. No coordinates. */
object Diag {
    @Synchronized fun log(ctx: Context, s: String) {
        android.util.Log.i("Raahi", s)
        runCatching {
            val f = File(ctx.getExternalFilesDir(null), "raahi.log")
            if (f.length() > 300_000) f.delete()
            f.appendText(SimpleDateFormat("dd HH:mm:ss", Locale.US).format(Date()) + " " + s + "\n")
        }
    }
}
