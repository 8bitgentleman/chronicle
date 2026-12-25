package local.oss.chronicle.features.library

import android.content.Context
import android.os.Bundle
import android.view.*
import android.widget.Toast
import android.widget.Toast.LENGTH_SHORT
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView.Adapter.StateRestorationPolicy
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
import com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_HIDDEN
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import local.oss.chronicle.R
import local.oss.chronicle.application.MainActivity
import local.oss.chronicle.data.local.PrefsRepo
import local.oss.chronicle.data.local.PrefsRepo.Companion.BOOK_COVER_STYLE_SQUARE
import local.oss.chronicle.data.local.PrefsRepo.Companion.VIEW_STYLE_COVER_GRID
import local.oss.chronicle.data.local.PrefsRepo.Companion.VIEW_STYLE_DETAILS_LIST
import local.oss.chronicle.data.local.PrefsRepo.Companion.VIEW_STYLE_TEXT_LIST
import local.oss.chronicle.data.model.Audiobook
import local.oss.chronicle.data.sources.plex.PlexConfig
import local.oss.chronicle.databinding.FragmentLibraryBinding
import local.oss.chronicle.navigation.Navigator
import local.oss.chronicle.util.observeEvent
import local.oss.chronicle.views.checkRadioButtonWithTag
import local.oss.chronicle.views.findOpenSheets
import timber.log.Timber
import javax.inject.Inject

/** TODO: refactor search to reuse code from Library + Home fragments */
class LibraryFragment : Fragment() {
    companion object {
        fun newInstance() = LibraryFragment()
    }

    @Inject
    lateinit var viewModelFactory: LibraryViewModel.Factory

    private val viewModel: LibraryViewModel by lazy {
        ViewModelProvider(this, viewModelFactory).get(LibraryViewModel::class.java)
    }

    @Inject
    lateinit var prefsRepo: PrefsRepo

    @Inject
    lateinit var navigator: Navigator

    @Inject
    lateinit var plexConfig: PlexConfig

    var adapter: AudiobookAdapter? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        Timber.i("Lib frag view create")
        val binding = FragmentLibraryBinding.inflate(inflater, container, false)
        binding.lifecycleOwner = viewLifecycleOwner
        binding.viewModel = viewModel
        binding.plexConfig = plexConfig

        adapter =
            AudiobookAdapter(
                prefsRepo.libraryBookViewStyle,
                true,
                prefsRepo.bookCoverStyle == BOOK_COVER_STYLE_SQUARE,
                object : AudiobookClick {
                    override fun onClick(audiobook: Audiobook) {
                        openAudiobookDetails(audiobook)
                    }

                    override fun onLongClick(audiobook: Audiobook): Boolean {
                        viewModel.promptToggleWatched(audiobook)
                        return true
                    }
                },
            ).apply {
                stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
            }

        binding.libraryGrid.adapter = adapter

        // Progress changes every second during playback, which shouldn't make covers flicker
        binding.libraryGrid.itemAnimator?.changeDuration = 0

        var shownListSettings: List<Any>? = null
        viewModel.books.observe(viewLifecycleOwner) { books ->
            val listSettings =
                with(prefsRepo) {
                    listOf(bookSortKey, isLibrarySortedDescending, hidePlayedAudiobooks, offlineMode)
                }
            val isListArrangedDifferently = shownListSettings != null && shownListSettings != listSettings
            shownListSettings = listSettings
            if (isListArrangedDifferently) {
                // submit an empty list to force a scroll-to-top, then when it is done, submit
                // the real list
                Timber.i("Updating book list: scroll to top")
                adapter?.submitList(null) { adapter?.submitList(books) }
            } else {
                adapter?.submitList(books)
            }
        }

        plexConfig.isConnected.observe(viewLifecycleOwner) { isConnected ->
            adapter?.setServerConnected(isConnected)
        }

        viewModel.viewStyle.observe(viewLifecycleOwner) { style ->
            Timber.i("View style is: $style")
            val isGrid =
                when (style) {
                    VIEW_STYLE_COVER_GRID -> true
                    VIEW_STYLE_DETAILS_LIST, VIEW_STYLE_TEXT_LIST -> false
                    else -> throw IllegalStateException("Unknown view style")
                }
            binding.libraryGrid.layoutManager =
                if (isGrid) {
                    GridLayoutManager(requireContext(), 3)
                } else {
                    LinearLayoutManager(requireContext())
                }
            adapter!!.viewStyle = style
        }
        binding.searchResultsList.adapter =
            AudiobookSearchAdapter(
                object : AudiobookClick {
                    override fun onClick(audiobook: Audiobook) {
                        openAudiobookDetails(audiobook)
                    }

                    override fun onLongClick(audiobook: Audiobook): Boolean {
                        viewModel.promptToggleWatched(audiobook)
                        return true
                    }
                },
            )

        binding.swipeToRefresh.setOnRefreshListener {
            viewModel.refreshData()
        }

        viewModel.isRefreshing.observe(viewLifecycleOwner) {
            binding.swipeToRefresh.isRefreshing = it
        }

        binding.sortByOptions.checkRadioButtonWithTag(prefsRepo.bookSortKey)
        binding.sortByOptions.setOnCheckedStateChangeListener { group: ChipGroup, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val key = group.findViewById<Chip>(checkedId).tag as String
            prefsRepo.bookSortKey = key
        }

        binding.viewStyles.checkRadioButtonWithTag(prefsRepo.libraryBookViewStyle)
        binding.viewStyles.setOnCheckedStateChangeListener { group: ChipGroup, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val key = group.findViewById<Chip>(checkedId).tag as String
            prefsRepo.libraryBookViewStyle = key
        }

        viewModel.messageForUser.observeEvent(viewLifecycleOwner) { message ->
            Toast.makeText(context, message.format(resources), LENGTH_SHORT).show()
        }

        val behavior = (binding.filterView.layoutParams) as CoordinatorLayout.LayoutParams
        (behavior.behavior as BottomSheetBehavior).addBottomSheetCallback(
            object :
                BottomSheetBehavior.BottomSheetCallback() {
                override fun onSlide(
                    bottomSheet: View,
                    slideOffset: Float,
                ) {}

                override fun onStateChanged(
                    bottomSheet: View,
                    newState: Int,
                ) {
                    // ignore in-between states
                    if (newState == STATE_EXPANDED || newState == STATE_HIDDEN) {
                        viewModel.setFilterMenuVisible(newState == STATE_EXPANDED)
                    }
                }
            },
        )

        viewModel.isFilterShown.observe(viewLifecycleOwner) { isFilterShown ->
            Timber.i("Showing filter view: $isFilterShown")
            val filterBottomSheetState =
                if (isFilterShown) {
                    STATE_EXPANDED
                } else {
                    STATE_HIDDEN
                }

            val params = binding.filterView.layoutParams as CoordinatorLayout.LayoutParams
            val bottomSheetBehavior = params.behavior as BottomSheetBehavior
            bottomSheetBehavior.state = filterBottomSheetState

            val openSheets = requireContext().findOpenSheets()
            if (isFilterShown) {
                openSheets?.add(binding.filterView) { viewModel.setFilterMenuVisible(false) }
            } else {
                openSheets?.remove(binding.filterView)
            }
        }

        (activity as AppCompatActivity).setSupportActionBar(binding.toolbar)

        val menuHost: MenuHost = requireActivity()
        menuHost.addMenuProvider(
            object : MenuProvider {
                override fun onCreateMenu(
                    menu: Menu,
                    menuInflater: MenuInflater,
                ) {
                    menuInflater.inflate(R.menu.library_menu, menu)
                    val searchView = menu.findItem(R.id.search).actionView as SearchView
                    val searchItem = menu.findItem(R.id.search)
                    val filterItem = menu.findItem(R.id.menu_filter)
                    val cacheItem = menu.findItem(R.id.download_all)

                    searchItem.setOnActionExpandListener(
                        object : MenuItem.OnActionExpandListener {
                            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                                filterItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                                cacheItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                                viewModel.setSearchActive(true)
                                return true
                            }

                            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                                filterItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                                cacheItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                                viewModel.setSearchActive(false)
                                return true
                            }
                        },
                    )

                    searchView.setOnQueryTextListener(
                        object : SearchView.OnQueryTextListener {
                            override fun onQueryTextSubmit(query: String?): Boolean {
                                return true
                            }

                            override fun onQueryTextChange(newText: String?): Boolean {
                                if (newText != null) {
                                    viewModel.search(newText)
                                }
                                return true
                            }
                        },
                    )
                }

                override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                    return when (menuItem.itemId) {
                        R.id.menu_filter -> {
                            viewModel.setFilterMenuVisible(
                                viewModel.isFilterShown.value?.not() ?: false,
                            )
                            true
                        }
                        R.id.download_all -> {
                            viewModel.promptDownloadAll()
                            true
                        }
                        R.id.search -> true
                        else -> false
                    }
                }
            },
            viewLifecycleOwner,
            Lifecycle.State.RESUMED,
        )

        return binding.root
    }

    private fun openAudiobookDetails(audiobook: Audiobook) {
        navigator.showDetails(audiobook.id, audiobook.title, audiobook.isCached)
    }

    override fun onAttach(context: Context) {
        (activity as MainActivity).activityComponent!!.inject(this)
        super.onAttach(context)
        Timber.i("Reattached!")
    }

    override fun onDestroyView() {
        view?.findViewById<View>(R.id.filter_view)?.let { context?.findOpenSheets()?.remove(it) }
        adapter = null
        super.onDestroyView()
    }

    interface AudiobookClick {
        fun onClick(audiobook: Audiobook)

        /**
         * Long-press on a library item: show the played/unplayed context menu.
         *
         * Returns `true` to consume the event so it does not also fire [onClick]. The default
         * implementation is a no-op returning `false`, so screens that share this interface
         * (Home, Collections) are unaffected unless they opt in.
         */
        fun onLongClick(audiobook: Audiobook): Boolean = false
    }
}
