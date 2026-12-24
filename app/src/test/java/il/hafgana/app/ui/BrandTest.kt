package il.hafgana.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrandTest {
    private val c get() = ApplicationProvider.getApplicationContext<App>()
    private fun save(name: String, b: Bitmap) = File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test fun launcherIconHasAllLayersAndStaysInsideTheSafeCircle() {
        val icon = c.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        assertNotNull(icon.monochrome)
        val b = Bitmap.createBitmap(1100, 432, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(Color.LTGRAY)
        icon.setBounds(16, 16, 416, 416); icon.draw(cv)
        icon.monochrome!!.mutate().apply { setTint(Color.BLACK); setBounds(430, 0, 862, 432); draw(cv) }
        var y = 20; for (px in listOf(24, 48, 72, 96)) { c.getDrawable(R.drawable.ic_megaphone)!!.mutate().apply { setTint(Color.BLACK); setBounds(900, y, 900 + px, y + px); draw(cv) }; y += px + 24 }
        save("brand", b)
        // Launchers may cut everything outside a circle of 66 of 108 units.
        val f = Bitmap.createBitmap(108, 108, Bitmap.Config.ARGB_8888); icon.foreground.apply { setBounds(0, 0, 108, 108); draw(Canvas(f)) }
        for (x in 0..107) for (yy in 0..107) if (Color.alpha(f.getPixel(x, yy)) > 40) assertTrue("$x,$yy", Math.hypot(x - 53.5, yy - 53.5) <= 36)
    }

    @Test fun everyKindHasItsOwnIconThatDraws() {
        for (ids in listOf(EventType.entries.map { it.icon }, Reason.entries.map { it.icon }, Legal.entries.map { it.icon }, Status.entries.map { it.icon }, Confidence.entries.map { it.icon })) {
            assertEquals(ids.size, ids.toSet().size)
            for (id in ids) { val b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888); c.getDrawable(id)!!.apply { setBounds(0, 0, 24, 24); draw(Canvas(b)) }; assertTrue(c.resources.getResourceName(id), (0 until 576).count { Color.alpha(b.getPixel(it % 24, it / 24)) > 60 } > 25) }
        }
    }

    private fun opens() {
        for (he in listOf(false, true)) {
            Store.get(c).edit { Settings(onboarded = false, hebrew = he) }
            ActivityScenario.launch(MainActivity::class.java).use { s -> s.onActivity { a -> assertFalse(a.isFinishing); Shots.take("activity_sdk${android.os.Build.VERSION.SDK_INT}_${if (he) "he" else "en"}") } }
        }
    }
    /** Hebrew is reversed in this picture: the simulated Android 8 has no bidi analysis, plain platform text shows the same. */
    @Test @Config(sdk = [26]) fun activityOpensOnAndroid8() { assertNotNull(c.getDrawable(R.drawable.splash_window)); opens() }
    @Test @Config(sdk = [28]) fun activityOpensOnAndroid9() = opens()
    @Test fun activityOpensOnAndroid14() { assertNotNull(c.getDrawable(R.drawable.splash_icon)); opens() }
}
