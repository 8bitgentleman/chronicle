package local.oss.chronicle.features.settings

import android.widget.Switch
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class SettingsSwitchRecyclingTest {
    /** Scrolling reuses the row of one setting to show another, which must not save anything */
    @Test
    fun `reusing a row for another setting does not change either setting`() {
        val saved = mutableListOf<Pair<String, Boolean>>()
        val row = Switch(ApplicationProvider.getApplicationContext())

        row.bindChecked(true) { saved += "first" to it }
        row.bindChecked(false) { saved += "second" to it }
        assertThat(saved).isEmpty()

        row.isChecked = true
        assertThat(saved).containsExactly("second" to true)
    }
}
