package com.ute.quanlydatban.ui.customer

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.text.Editable
import android.text.TextWatcher
import android.Manifest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.databinding.FragmentHomeBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.viewmodel.HomeViewModel
import com.ute.quanlydatban.viewmodel.CheckInViewModel
import com.ute.quanlydatban.ui.customer.booking.TableQRScanActivity
import com.ute.quanlydatban.util.removeAccents
import com.ute.quanlydatban.util.LocationUtil

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val viewModel by lazy {
        ViewModelProvider(requireActivity(), HomeViewModel.Factory)[HomeViewModel::class.java]
    }

    private lateinit var restaurantAdapter: RestaurantAdapter
    private var activeTableBooking: Booking? = null
    private val searchHandler = Handler(Looper.getMainLooper())
    private var pendingSearch: Runnable? = null
    private val locationPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) requestHomeLocation() else if (_binding != null) {
            SnackbarHelper.show(binding.root, getString(R.string.location_permission_denied))
        }
    }

    private val checkInViewModel by lazy {
        ViewModelProvider(requireActivity(), CheckInViewModel.Factory())[CheckInViewModel::class.java]
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupCategoryChips()
        setupSearchBar()
        setupNotifications()
        setupRetryButton()
        observeViewModel()
        binding.tvOrderActiveTable.visibility = View.GONE
        if (LocationUtil.hasPermission(requireContext())) requestHomeLocation()
        else {
            val preferences = requireContext().getSharedPreferences(LOCATION_PREFERENCES, android.content.Context.MODE_PRIVATE)
            if (!preferences.getBoolean(LOCATION_PERMISSION_ASKED, false)) {
                preferences.edit().putBoolean(LOCATION_PERMISSION_ASKED, true).apply()
                locationPermissionRequest.launch(arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncSearchField()
        updateCategoryChipStyles(viewModel.selectedCategory.value ?: getString(R.string.home_category_all))
        applyHomeFilters()
        refreshActiveTableBooking()
    }

    override fun onStart() {
        super.onStart()
        viewModel.startListeningUnreadNotifications()
    }

    override fun onStop() {
        viewModel.stopListeningUnreadNotifications()
        super.onStop()
    }

    private fun refreshActiveTableBooking() {
        activeTableBooking = null
        binding.tvOrderActiveTable.visibility = View.GONE
        checkInViewModel.getActiveDiningBooking { result ->
            if (!isAdded || _binding == null) return@getActiveDiningBooking
            requireActivity().runOnUiThread {
                if (!isAdded || _binding == null) return@runOnUiThread
                val booking = result.getOrNull()
                if (booking?.status != com.ute.quanlydatban.data.model.BookingStatus.SERVING.name) {
                    activeTableBooking = null
                    binding.tvOrderActiveTable.visibility = View.GONE
                    return@runOnUiThread
                }
                activeTableBooking = booking
                binding.tvOrderActiveTable.visibility = View.VISIBLE
            }
        }
    }

    private fun setupNotifications() {
        binding.ivNotifications.setOnClickListener {
            findNavController().navigate(
                R.id.action_customerHomeFragment_to_customerNotificationFragment
            )
        }
    }

    private fun setupRecyclerView() {
        restaurantAdapter = RestaurantAdapter { restaurant ->
            val intent = Intent(requireContext(), RestaurantDetailActivity::class.java).apply {
                putExtra(RestaurantDetailActivity.EXTRA_RESTAURANT_ID, restaurant.id)
            }
            startActivity(intent)
        }

        binding.rvRestaurants.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = restaurantAdapter
        }
    }

    private fun setupCategoryChips() {
        val chips = listOf(
            binding.tvCategoryAll to getString(R.string.home_category_all),
            binding.tvCategoryVietnamese to getString(R.string.home_category_vietnamese),
            binding.tvCategoryCoffee to getString(R.string.home_category_coffee),
            binding.tvCategoryHotpot to getString(R.string.home_category_hotpot)
        )

        fun selectChip(targetCategory: String) {
            updateCategoryChipStyles(targetCategory)
            viewModel.setSelectedCategory(targetCategory)
        }

        selectChip(viewModel.selectedCategory.value ?: getString(R.string.home_category_all))

        chips.forEach { (chipView, cat) ->
            chipView.setOnClickListener {
                selectChip(cat)
            }
        }
    }

    private fun updateCategoryChipStyles(selectedCategory: String) {
        val chips = listOf(
            binding.tvCategoryAll to getString(R.string.home_category_all),
            binding.tvCategoryVietnamese to getString(R.string.home_category_vietnamese),
            binding.tvCategoryCoffee to getString(R.string.home_category_coffee),
            binding.tvCategoryHotpot to getString(R.string.home_category_hotpot)
        )
        chips.forEach { (chipView, category) ->
            val selected = category.equals(selectedCategory, ignoreCase = true)
            chipView.isSelected = selected
            chipView.setTypeface(
                null,
                if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
        }
    }

    private fun setupSearchBar() {
        binding.etHomeSearch.setText(viewModel.searchQuery.value.orEmpty())
        binding.etHomeSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString().orEmpty()
                binding.btnClearHomeSearch.visibility = if (query.isBlank()) View.GONE else View.VISIBLE
                viewModel.setSearchQuery(query)
                scheduleHomeFilter()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.btnClearHomeSearch.setOnClickListener {
            binding.etHomeSearch.text?.clear()
            binding.etHomeSearch.requestFocus()
            binding.etHomeSearch.post {
                (requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(binding.etHomeSearch, 0)
            }
        }
        binding.etHomeSearch.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                cancelPendingHomeFilter()
                applyHomeFilters()
                hideKeyboard(clearFocus = true)
                true
            } else false
        }
        binding.ivFilterButton.setOnClickListener {
            hideKeyboard(clearFocus = true)
            try {
                findNavController().navigate(R.id.action_customerHomeFragment_to_searchFilterFragment)
            } catch (e: Exception) {
                findNavController().navigate(R.id.searchFilterFragment)
            }
        }
        binding.nsvHome.setOnScrollChangeListener { _, _, _, _, _ ->
            if (binding.etHomeSearch.hasFocus()) hideKeyboard(clearFocus = true)
        }
    }

    private fun syncSearchField() {
        val query = viewModel.searchQuery.value.orEmpty()
        if (binding.etHomeSearch.text?.toString() != query) binding.etHomeSearch.setText(query)
        binding.btnClearHomeSearch.visibility = if (query.isBlank()) View.GONE else View.VISIBLE
    }

    private fun scheduleHomeFilter() {
        cancelPendingHomeFilter()
        val task = Runnable { applyHomeFilters() }
        pendingSearch = task
        searchHandler.postDelayed(task, HOME_SEARCH_DEBOUNCE_MS)
    }

    private fun cancelPendingHomeFilter() {
        pendingSearch?.let(searchHandler::removeCallbacks)
        pendingSearch = null
    }

    private fun applyHomeFilters() {
        if (_binding == null || viewModel.isLoading.value == true || viewModel.errorMessage.value != null) return
        val query = removeAccents(binding.etHomeSearch.text?.toString().orEmpty().trim())
        val selectedCategory = viewModel.selectedCategory.value ?: getString(R.string.home_category_all)
        val allCategory = getString(R.string.home_category_all)
        val minimumRating = viewModel.minRating.value ?: 0.0
        val results = viewModel.restaurants.value.orEmpty().filter { restaurant ->
            val matchesQuery = query.isEmpty() || listOf(restaurant.name, restaurant.address, restaurant.category)
                .any { removeAccents(it).contains(query) }
            val matchesCategory = selectedCategory.equals(allCategory, ignoreCase = true) ||
                removeAccents(restaurant.category).equals(removeAccents(selectedCategory), ignoreCase = true)
            matchesQuery && matchesCategory && restaurant.rating >= minimumRating
        }
        restaurantAdapter.submitList(results)
        binding.layoutStates.root.visibility = View.GONE
        binding.rvRestaurants.visibility = if (results.isEmpty()) View.GONE else View.VISIBLE
        binding.tvSearchEmpty.visibility = if (results.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun hideKeyboard(clearFocus: Boolean) {
        val inputMethodManager = requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
        inputMethodManager.hideSoftInputFromWindow(binding.etHomeSearch.windowToken, 0)
        if (clearFocus) binding.etHomeSearch.clearFocus()
    }

    private fun setupRetryButton() {
        binding.layoutStates.btnRetry.setOnClickListener {
            viewModel.loadRestaurants()
        }
    }

    private fun requestHomeLocation() {
        LocationUtil.requestCurrentLocation(requireContext()) { result ->
            if (!isAdded || _binding == null) return@requestCurrentLocation
            result.onSuccess {
                restaurantAdapter.notifyDataSetChanged()
            }.onFailure { error ->
                restaurantAdapter.notifyDataSetChanged()
                val message = when (error.message) {
                    LocationUtil.ERROR_LOCATION_DISABLED -> R.string.location_disabled
                    LocationUtil.ERROR_PERMISSION_REQUIRED -> R.string.location_permission_denied
                    else -> R.string.location_unavailable
                }
                SnackbarHelper.show(binding.root, getString(message))
            }
        }
    }

    private fun observeViewModel() {
        binding.tvOrderActiveTable.setOnClickListener {
            openServingActions(activeTableBooking)
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (loading) {
                UiStateHelper.showLoading(binding.layoutStates.root)
                binding.layoutStates.root.visibility = View.VISIBLE
                binding.rvRestaurants.visibility = View.GONE
                binding.tvSearchEmpty.visibility = View.GONE
            } else if (viewModel.errorMessage.value == null) {
                applyHomeFilters()
            }
        }

        viewModel.unreadNotificationCount.observe(viewLifecycleOwner) { count ->
            if (_binding == null) return@observe
            binding.tvUnreadNotificationBadge.text = if (count >= 100) "99+" else count.toString()
            binding.tvUnreadNotificationBadge.visibility = if (count > 0) View.VISIBLE else View.GONE
        }

        viewModel.notificationBadgeError.observe(viewLifecycleOwner) { hasError ->
            if (hasError == true && _binding != null) {
                SnackbarHelper.show(binding.root, getString(R.string.customer_notification_badge_error))
                viewModel.clearNotificationBadgeError()
            }
        }

        viewModel.errorMessage.observe(viewLifecycleOwner) { error ->
            if (error != null) {
                UiStateHelper.showError(binding.layoutStates.root, error)
                binding.layoutStates.root.visibility = View.VISIBLE
                binding.rvRestaurants.visibility = View.GONE
                binding.tvSearchEmpty.visibility = View.GONE
                SnackbarHelper.show(binding.root, error) {
                    viewModel.loadRestaurants()
                }
            } else if (viewModel.isLoading.value == false) {
                applyHomeFilters()
            }
        }

        viewModel.restaurants.observe(viewLifecycleOwner) { applyHomeFilters() }
        viewModel.selectedCategory.observe(viewLifecycleOwner) {
            updateCategoryChipStyles(it ?: getString(R.string.home_category_all))
            applyHomeFilters()
        }
        viewModel.minRating.observe(viewLifecycleOwner) { applyHomeFilters() }
    }

    private fun openServingActions(booking: Booking?) {
        if (booking == null) return
        startActivity(Intent(requireContext(), TableQRScanActivity::class.java).apply {
            putExtra(TableQRScanActivity.EXTRA_BOOKING_ID, booking.id)
            putExtra(TableQRScanActivity.EXTRA_RESTAURANT_ID, booking.restaurantId)
            putExtra(TableQRScanActivity.EXTRA_QUICK_ACTIONS_ONLY, true)
        })
    }

    override fun onDestroyView() {
        cancelPendingHomeFilter()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val HOME_SEARCH_DEBOUNCE_MS = 300L
        private const val LOCATION_PREFERENCES = "home_location_permission"
        private const val LOCATION_PERMISSION_ASKED = "asked_once"
    }
}
