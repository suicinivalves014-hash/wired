package com.wired.scripture

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.platform.app.InstrumentationRegistry
import android.content.Context
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisualSmokeTest {
    @Test
    fun capturePrimaryScreensAndDiaryMoodSelector() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        app.getSharedPreferences("wired_settings", Context.MODE_PRIVATE).edit().putBoolean("chemandu_daily_enabled", false).commit()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.executeShellCommand("mkdir -p /sdcard/Download/wired-visual")

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertNotNull(device.wait(Until.findObject(By.text("PRESENT DAY... PRESENT TIME.")), 5_000))
            capture(device, "01-home")
            tap(device, "READ"); capture(device, "02-read")
            tap(device, "BABEL"); capture(device, "03-books")
            tap(device, "INVESTIGACIÓN"); capture(device, "04-research")
            tap(device, "DOMINIO PÚBLICO"); capture(device, "05-public-domain")
            tap(device, "ARCHIVE"); capture(device, "06-sound")
            tap(device, "CINE"); capture(device, "07-cinema")
            tap(device, "MEMORY"); capture(device, "08-memory")
            tap(device, ">_"); capture(device, "09-terminal")
            assertNotNull(device.wait(Until.findObject(By.desc("Configuración")), 3_000))
            device.findObject(By.desc("Configuración")).click(); capture(device, "10-settings")

            scenario.onActivity { activity ->
                val authenticated = MainActivity::class.java.getDeclaredField("chemanduAuthenticated").apply { isAccessible = true }
                authenticated.setBoolean(activity, true)
                MainActivity::class.java.getDeclaredMethod("showTab", String::class.java).apply { isAccessible = true }.invoke(activity, "chemandu.exe")
            }
            device.waitForIdle()
            capture(device, "11-journal")
            tapContains(device, "ESCRIBIR UN FRAGMENTO")
            capture(device, "12-journal-moods")
        }
    }

    private fun tap(device: UiDevice, text: String) {
        val item = device.wait(Until.findObject(By.text(text)), 5_000)
        assertNotNull("No se encontró el control '$text'.", item)
        item!!.click()
        device.waitForIdle()
    }

    private fun tapContains(device: UiDevice, text: String) {
        val item = device.wait(Until.findObject(By.textContains(text)), 5_000)
        assertNotNull("No se encontró el control que contiene '$text'.", item)
        item!!.click()
        device.waitForIdle()
    }

    private fun capture(device: UiDevice, name: String) {
        device.waitForIdle()
        val path = "/sdcard/Download/wired-visual/$name.png"
        device.executeShellCommand("screencap -p $path")
        assertTrue("No se pudo capturar $name.", device.executeShellCommand("test -s $path && echo ok").contains("ok"))
    }
}

