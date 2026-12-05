package com.matali.kadran

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class FaceBuildTest {
    @Test
    fun buildAll() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val out = File(System.getenv("KADRAN_OUT") ?: "build/kadran-out").apply { mkdirs() }
        for (style in FaceStore.defaults(ctx)) {
            val spec = FaceRenderer.build(ctx, style)
            File(out, style.id + ".png").outputStream().use { FaceRenderer.preview(spec).compress(Bitmap.CompressFormat.PNG, 100, it) }
            HwtBuilder.write(spec, style.name, File(out, style.id + ".hwt"))
        }
    }
}
