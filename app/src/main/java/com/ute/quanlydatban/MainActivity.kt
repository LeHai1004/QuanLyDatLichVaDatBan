package com.ute.quanlydatban

import android.os.Bundle
import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import com.ute.quanlydatban.databinding.ActivityMainBinding
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.ui.owner.OwnerProfileFragment
import com.ute.quanlydatban.ui.customer.booking.QRScanActivity
import com.ute.quanlydatban.ui.customer.booking.TableQRScanActivity
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.CheckInViewModel

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController
    private var isCheckingCheckInEligibility = false
    private var activeServingBooking: com.ute.quanlydatban.data.model.Booking? = null

    private val checkInViewModel by lazy {
        ViewModelProvider(this, CheckInViewModel.Factory())[CheckInViewModel::class.java]
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { _ ->
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val basePaddingLeft = binding.root.paddingLeft
        val basePaddingTop = binding.root.paddingTop
        val basePaddingRight = binding.root.paddingRight
        val basePaddingBottom = binding.root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(
                basePaddingLeft + systemBars.left,
                basePaddingTop + systemBars.top,
                basePaddingRight + systemBars.right,
                basePaddingBottom + systemBars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)

        val role = intent.getStringExtra(EXTRA_ROLE)?.lowercase()
        val isOwner = (role == ROLE_OWNER)

        val navHostFragment =
            supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
        if (navHostFragment == null) {
            SnackbarHelper.show(binding.root, getString(R.string.state_error))
            finish()
            return
        }
        navController = navHostFragment.navController

        val graph = navController.navInflater.inflate(R.navigation.nav_graph)
        val startDest = if (isOwner) {
            R.id.ownerOverviewFragment
        } else {
            R.id.customerHomeFragment
        }
        graph.setStartDestination(startDest)
        navController.graph = graph

        setupNavigation(isOwner)
        navigateFromNotificationIntent(isOwner)
        checkNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        navigateFromNotificationIntent(intent.getStringExtra(EXTRA_ROLE)?.lowercase() == ROLE_OWNER)
    }

    private fun navigateFromNotificationIntent(isOwner: Boolean) {
        if (isOwner) return
        val destination = intent.getStringExtra(EXTRA_NAVIGATE_TO) ?: return
        intent.removeExtra(EXTRA_NAVIGATE_TO)
        when (destination) {
            DESTINATION_CUSTOMER_NOTIFICATION ->
                navController.navigate(com.ute.quanlydatban.R.id.customerNotificationFragment)
            DESTINATION_CUSTOMER_HOME -> {
                if (navController.currentDestination?.id != com.ute.quanlydatban.R.id.customerHomeFragment &&
                    !navController.popBackStack(com.ute.quanlydatban.R.id.customerHomeFragment, false)
                ) {
                    navController.navigate(com.ute.quanlydatban.R.id.customerHomeFragment)
                }
                selectCustomerTab(0)
            }
        }
    }

    private fun checkNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun setupNavigation(isOwner: Boolean) {
        if (isOwner) {
            binding.llNavCustomer.visibility = View.GONE
            binding.llNavOwner.visibility = View.VISIBLE
            setOwnerNavigation()
        } else {
            binding.llNavOwner.visibility = View.GONE
            binding.llNavCustomer.visibility = View.VISIBLE
            setCustomerNavigation()
        }

        navController.addOnDestinationChangedListener { _, destination, arguments ->
            if (isOwner) {
                when (destination.id) {
                    R.id.ownerOverviewFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectOwnerTab(0)
                    }
                    R.id.ownerBookingFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectOwnerTab(1)
                    }
                    R.id.ownerTablePlaceholderFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectOwnerTab(2)
                    }
                    R.id.ownerMenuPlaceholderFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectOwnerTab(3)
                    }
                    R.id.ownerHistoryFragment, R.id.ownerWaitlistFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectOwnerTab(0)
                    }
                    R.id.ownerProfileFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        val showBackButton = arguments
                            ?.getBoolean(OwnerProfileFragment.ARG_SHOW_BACK_BUTTON, false) == true
                        selectOwnerTab(if (showBackButton) 0 else 4)
                    }
                    else -> {
                        binding.llNavBottom.visibility = View.GONE
                    }
                }
            } else {
                when (destination.id) {
                    R.id.customerHomeFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectCustomerTab(0)
                    }
                    R.id.customerBookingFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectCustomerTab(1)
                    }
                    R.id.customerHistoryFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectCustomerTab(2)
                    }
                    R.id.customerProfileFragment -> {
                        binding.llNavBottom.visibility = View.VISIBLE
                        selectCustomerTab(3)
                    }
                    else -> {
                        binding.llNavBottom.visibility = View.GONE
                    }
                }
            }
        }
    }

    private fun setCustomerNavigation() {
        setCustomerNavLabels(
            R.string.nav_home,
            R.string.nav_checkin,
            R.string.nav_history,
            R.string.nav_profile
        )
        setCustomerNavIcons(
            R.drawable.ic_nav_home,
            R.drawable.ic_nav_calendar,
            R.drawable.ic_nav_history,
            R.drawable.ic_nav_profile
        )
        binding.llNavBottom.visibility = View.VISIBLE
        configureCustomerTab(binding.llNavItem1, R.id.customerHomeFragment, 0)
        configureCustomerTab(binding.llNavItem2, R.id.customerBookingFragment, 1)
        configureCustomerTab(binding.llNavItem3, R.id.customerHistoryFragment, 2)
        configureCustomerTab(binding.llNavItem4, R.id.customerProfileFragment, 3)
        selectCustomerTab(0)
        refreshCustomerServiceTab()
    }

    private fun setOwnerNavigation() {
        binding.llNavBottom.visibility = View.VISIBLE
        configureOwnerTab(binding.llOwnerNavItem1, R.id.ownerOverviewFragment, 0)
        configureOwnerTab(binding.llOwnerNavItem2, R.id.ownerBookingFragment, 1)
        configureOwnerTab(binding.llOwnerNavItem3, R.id.ownerTablePlaceholderFragment, 2)
        configureOwnerTab(binding.llOwnerNavItem4, R.id.ownerMenuPlaceholderFragment, 3)
        configureOwnerTab(binding.llOwnerNavItem5, R.id.ownerProfileFragment, 4)
        selectOwnerTab(0)
    }

    private fun configureCustomerTab(item: LinearLayout, destinationId: Int, index: Int) {
        item.setOnClickListener {
            if (index == CUSTOMER_BOOKING_TAB_INDEX) {
                if (isCheckingCheckInEligibility) return@setOnClickListener
                isCheckingCheckInEligibility = true
                checkInViewModel.getActiveDiningBooking { diningResult ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        val servingBooking = diningResult.getOrNull()?.takeIf {
                            it.status == BookingStatus.SERVING.name
                        }
                        if (servingBooking != null) {
                            activeServingBooking = servingBooking
                            updateCustomerServiceTab(true)
                            openServingActions(servingBooking, index)
                        } else {
                            openCheckInFlow(index)
                        }
                    }
                }
                return@setOnClickListener
            }
            if (navController.currentDestination?.id != destinationId) {
                val options = androidx.navigation.NavOptions.Builder()
                    .setLaunchSingleTop(true)
                    .setRestoreState(true)
                    .setPopUpTo(navController.graph.startDestinationId, false, true)
                    .build()
                navController.navigate(destinationId, null, options)
            }
            selectCustomerTab(index)
        }
    }

    private fun openCheckInFlow(index: Int) {
        checkInViewModel.getTodayActiveBooking { result ->
            runOnUiThread {
                isCheckingCheckInEligibility = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    result.isFailure -> {
                        SnackbarHelper.show(binding.root, getString(R.string.qr_scan_error_generic))
                        restoreCustomerTabForCurrentDestination()
                    }
                    result.getOrNull() == null -> {
                        SnackbarHelper.show(binding.root, getString(R.string.checkin_no_booking_today))
                        restoreCustomerTabForCurrentDestination()
                    }
                    result.getOrNull()?.status == BookingStatus.CONFIRMED.name -> {
                        val booking = result.getOrNull() ?: return@runOnUiThread
                        startActivity(Intent(this, QRScanActivity::class.java).apply {
                            putExtra(QRScanActivity.EXTRA_BOOKING_ID, booking.id)
                            putExtra(QRScanActivity.EXTRA_RESTAURANT_ID, booking.restaurantId)
                        })
                        selectCustomerTab(index)
                    }
                    result.getOrNull()?.status == BookingStatus.CHECKED_IN.name -> {
                        SnackbarHelper.show(binding.root, getString(R.string.checkin_success_order_wait_staff))
                        restoreCustomerTabForCurrentDestination()
                    }
                    else -> {
                        SnackbarHelper.show(binding.root, getString(R.string.checkin_no_booking_today))
                        restoreCustomerTabForCurrentDestination()
                    }
                }
            }
        }
    }

    private fun restoreCustomerTabForCurrentDestination() {
        when (navController.currentDestination?.id) {
            R.id.customerHomeFragment -> selectCustomerTab(0)
            R.id.customerBookingFragment -> selectCustomerTab(1)
            R.id.customerHistoryFragment -> selectCustomerTab(2)
            R.id.customerProfileFragment -> selectCustomerTab(3)
        }
    }

    private fun openServingActions(booking: com.ute.quanlydatban.data.model.Booking, index: Int) {
        isCheckingCheckInEligibility = false
        startActivity(Intent(this, TableQRScanActivity::class.java).apply {
            putExtra(TableQRScanActivity.EXTRA_BOOKING_ID, booking.id)
            putExtra(TableQRScanActivity.EXTRA_RESTAURANT_ID, booking.restaurantId)
            putExtra(TableQRScanActivity.EXTRA_QUICK_ACTIONS_ONLY, true)
        })
        selectCustomerTab(index)
    }

    private fun refreshCustomerServiceTab() {
        checkInViewModel.getActiveDiningBooking { result ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                activeServingBooking = result.getOrNull()?.takeIf {
                    it.status == BookingStatus.SERVING.name
                }
                updateCustomerServiceTab(activeServingBooking != null)
            }
        }
    }

    private fun updateCustomerServiceTab(isServing: Boolean) {
        binding.tvNav2.setText(if (isServing) R.string.nav_order_table else R.string.nav_checkin)
        binding.ivNav2.setImageResource(if (isServing) R.drawable.ic_nav_order else R.drawable.ic_nav_calendar)
        binding.ivNav2.contentDescription = getString(if (isServing) R.string.nav_order_table else R.string.nav_checkin)
    }

    override fun onResume() {
        super.onResume()
        if (::navController.isInitialized && intent.getStringExtra(EXTRA_ROLE)?.lowercase() != ROLE_OWNER) {
            refreshCustomerServiceTab()
        }
    }

    private fun configureOwnerTab(item: LinearLayout, destinationId: Int, index: Int) {
        item.setOnClickListener {
            if (navController.currentDestination?.id != destinationId) {
                val options = androidx.navigation.NavOptions.Builder()
                    .setLaunchSingleTop(true)
                    .setRestoreState(true)
                    .setPopUpTo(navController.graph.startDestinationId, false, true)
                    .build()
                navController.navigate(destinationId, null, options)
            }
            selectOwnerTab(index)
        }
    }

    private fun setCustomerNavLabels(vararg labels: Int) {
        val views = listOf(binding.tvNav1, binding.tvNav2, binding.tvNav3, binding.tvNav4)
        labels.forEachIndexed { index, label ->
            views[index].setText(label)
        }
    }

    private fun setCustomerNavIcons(vararg icons: Int) {
        val views = listOf(binding.ivNav1, binding.ivNav2, binding.ivNav3, binding.ivNav4)
        icons.forEachIndexed { index, icon ->
            views[index].setImageResource(icon)
        }
    }

    private fun selectCustomerTab(index: Int) {
        val labels = listOf(binding.tvNav1, binding.tvNav2, binding.tvNav3, binding.tvNav4)
        val icons = listOf(binding.ivNav1, binding.ivNav2, binding.ivNav3, binding.ivNav4)
        val active = getColor(R.color.booktable_orange)
        val muted = getColor(R.color.booktable_muted)
        labels.forEachIndexed { i, label ->
            label.setTextColor(if (i == index) active else muted)
            label.setTypeface(
                label.typeface,
                if (i == index) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
        }
        icons.forEachIndexed { i, icon ->
            icon.setColorFilter(if (i == index) active else muted)
        }
    }

    private fun selectOwnerTab(index: Int) {
        val pillContainers = listOf(
            binding.flOwnerNavIcon1,
            binding.flOwnerNavIcon2,
            binding.flOwnerNavIcon3,
            binding.flOwnerNavIcon4,
            binding.flOwnerNavIcon5
        )
        val icons = listOf(
            binding.ivOwnerNav1,
            binding.ivOwnerNav2,
            binding.ivOwnerNav3,
            binding.ivOwnerNav4,
            binding.ivOwnerNav5
        )
        val labels = listOf(
            binding.tvOwnerNav1,
            binding.tvOwnerNav2,
            binding.tvOwnerNav3,
            binding.tvOwnerNav4,
            binding.tvOwnerNav5
        )
        val activeColor = getColor(R.color.booktable_orange)
        val mutedColor = getColor(R.color.booktable_muted)

        pillContainers.forEachIndexed { i, container ->
            if (i == index) {
                container.setBackgroundResource(R.drawable.bg_nav_tab_selected)
            } else {
                container.background = null
            }
        }

        icons.forEachIndexed { i, icon ->
            icon.setColorFilter(if (i == index) activeColor else mutedColor)
        }

        labels.forEachIndexed { i, label ->
            label.setTextColor(if (i == index) activeColor else mutedColor)
            label.setTypeface(
                label.typeface,
                if (i == index) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
            )
        }
    }

    companion object {
        private const val CUSTOMER_BOOKING_TAB_INDEX = 1
        const val EXTRA_ROLE = "role"
        const val ROLE_CUSTOMER = "customer"
        const val ROLE_OWNER = "owner"
        const val EXTRA_NAVIGATE_TO = "EXTRA_NAVIGATE_TO"
        const val DESTINATION_CUSTOMER_NOTIFICATION = "customerNotificationFragment"
        const val DESTINATION_CUSTOMER_HOME = "customerHomeFragment"
        const val DELAY_REJECT_MS = 1800L
    }
}
