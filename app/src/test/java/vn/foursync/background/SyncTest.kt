package vn.foursync.background

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import vn.foursync.sync.Summary

/** Android 14 and later, where a job does the work. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncTest {
    private val app = RuntimeEnvironment.getApplication()

    @Test fun `a finished sync is not on hold although Android still lists its job`() {
        assertTrue(Sync.start(app, listOf("g")))
        assertTrue(Sync.isOnHold(app))
        Sync.finish(app, Summary(uploaded = 1))
        assertFalse(Sync.isOnHold(app))
        assertTrue(Sync.start(app, listOf("g")))
        assertTrue(Sync.isOnHold(app))
    }
}
