package vn.foursync.background

import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.foursync.data.Settings
import vn.foursync.sync.Group
import java.net.ServerSocket
import kotlin.concurrent.thread

/** The path used on Android 11 to 13: run in a foreground service, tell the result, stop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 33])
class SyncServiceTest {
    @Test fun `runs, reports the error code and stops itself`() {
        val app = RuntimeEnvironment.getApplication()
        ServerSocket(0).use { socket ->
            thread(isDaemon = true) {
                socket.accept().use {
                    it.getInputStream().read(ByteArray(4096))
                    it.getOutputStream().write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray())
                }
            }
            Settings(app).saveServer("http://127.0.0.1:${socket.localPort}", "bad", "")
            Settings(app).saveGroup(Group("g", "a", "A", emptyList(), deleteAfter = false))
            val service = Robolectric.buildService(SyncService::class.java, Intent().putExtra(Sync.GROUPS, arrayOf("g"))).create().startCommand(0, 1)
            assertEquals(Notifications.RUNNING_ID, shadowOf(service.get()).lastForegroundNotificationId)
            repeat(50) {
                Thread.sleep(50)
                shadowOf(Looper.getMainLooper()).idle()
                if (shadowOf(service.get()).isStoppedBySelf) return@repeat
            }
            assertTrue(shadowOf(service.get()).isStoppedBySelf)
            assertNull(SyncRunner.progress)
            assertTrue("IMMICH-401" in Settings(app).lastResult)
            service.destroy()
            assertEquals("only the result is left", 1, shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.size)
        }
    }
}
