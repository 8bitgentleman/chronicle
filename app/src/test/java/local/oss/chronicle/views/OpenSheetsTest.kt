package local.oss.chronicle.views

import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class OpenSheetsTest {
    private val openSheets = OpenSheets()
    private val closed = mutableListOf<String>()
    private val screen = FrameLayout(ApplicationProvider.getApplicationContext())
    private val player = FrameLayout(ApplicationProvider.getApplicationContext())

    @Test
    fun `back closes the sheet opened last, one at a time`() {
        open("filter", screen)
        open("prompt", screen)

        assertThat(openSheets.closeTopmost(screen)).isTrue()
        assertThat(closed).containsExactly("prompt")
        assertThat(openSheets.closeTopmost(screen)).isTrue()
        assertThat(closed).containsExactly("prompt", "filter").inOrder()
        assertThat(openSheets.closeTopmost(screen)).isFalse()
    }

    @Test
    fun `back ignores a sheet hidden behind the player`() {
        open("filter", screen)

        assertThat(openSheets.closeTopmost(player)).isFalse()
        assertThat(closed).isEmpty()
    }

    @Test
    fun `back ignores a sheet which was already closed`() {
        val sheet = open("filter", screen)
        openSheets.remove(sheet)

        assertThat(openSheets.closeTopmost(screen)).isFalse()
    }

    private fun open(
        name: String,
        container: FrameLayout,
    ): View {
        val sheet = View(container.context)
        FrameLayout(container.context).also(container::addView).addView(sheet)
        openSheets.add(sheet) { closed += name }
        return sheet
    }
}
