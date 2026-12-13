package com.ute.quanlydatban.ui.customer.invite

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.snackbar.Snackbar
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.firebase.auth.FirebaseAuth
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.MenuItem
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.data.repository.OrderRepository
import com.ute.quanlydatban.databinding.ActivityInviteFriendsBinding
import com.ute.quanlydatban.databinding.SheetInviteMenuBinding
import com.ute.quanlydatban.ui.auth.LoginActivity
import com.ute.quanlydatban.util.AppDialog
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.formatMoney
import com.ute.quanlydatban.viewmodel.InviteFriendsViewModel

class InviteFriendsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_RESTAURANT_ID = "extra_restaurant_id"
        const val EXTRA_INVITE_CODE = "extra_invite_code"
        const val EXTRA_OPEN_JOIN_DIALOG = "extra_open_join_dialog"
        private const val PREFS_NAME = "booktable_invite_prefs"
        private const val KEY_PENDING_CODE = "key_pending_invite_code"
        private const val COPY_FEEDBACK_DURATION_MS = 2_000L

        fun newIntent(context: Context, bookingId: String, restaurantId: String? = null): Intent {
            return Intent(context, InviteFriendsActivity::class.java).apply {
                putExtra(EXTRA_BOOKING_ID, bookingId)
                putExtra(EXTRA_RESTAURANT_ID, restaurantId)
            }
        }

        fun newJoinIntent(context: Context): Intent =
            Intent(context, InviteFriendsActivity::class.java).putExtra(EXTRA_OPEN_JOIN_DIALOG, true)
    }

    private lateinit var binding: ActivityInviteFriendsBinding
    private val viewModel: InviteFriendsViewModel by viewModels { InviteFriendsViewModel.Factory }

    private lateinit var guestAdapter: InviteGuestAdapter
    private val orderRepository by lazy { OrderRepository() }

    private var currentBookingId: String = ""
    private var currentRestaurantId: String = ""
    private var isProfileCodeEntry: Boolean = false
    private var copyButtonResetRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityInviteFriendsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        currentBookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        currentRestaurantId = intent.getStringExtra(EXTRA_RESTAURANT_ID).orEmpty()
        val incomingCode = intent.getStringExtra(EXTRA_INVITE_CODE).orEmpty()
        isProfileCodeEntry = incomingCode.isNotBlank()

        setupToolbar()
        setupButtons()
        setupRecyclerView()
        binding.cardInviteCode.visibility = View.GONE
        binding.llInviteActions.visibility = View.GONE
        observeViewModel()

        if (currentBookingId.isNotBlank()) {
            viewModel.initialize(currentBookingId, currentRestaurantId)
        } else if (incomingCode.isNotBlank()) {
            handleIncomingCode(incomingCode)
        } else if (intent.getBooleanExtra(EXTRA_OPEN_JOIN_DIALOG, false)) {
            showEnterCodeDialog()
        } else {
            checkPendingCodeOnResume()
        }
    }

    override fun onResume() {
        super.onResume()
        checkPendingCodeOnResume()
    }

    override fun onDestroy() {
        copyButtonResetRunnable?.let(binding.btnCopyCode::removeCallbacks)
        super.onDestroy()
    }

    private fun checkPendingCodeOnResume() {
        if (FirebaseAuth.getInstance().currentUser != null) {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val pendingCode = prefs.getString(KEY_PENDING_CODE, null)
            if (!pendingCode.isNullOrBlank()) {
                prefs.edit().remove(KEY_PENDING_CODE).apply()
                handleIncomingCode(pendingCode)
            }
        }
    }

    private fun setupToolbar() {
        binding.ivBack.setOnClickListener {
            finish()
        }
    }

    private fun setupButtons() {
        // Sao chép mã
        binding.btnCopyCode.setOnClickListener {
            val code = viewModel.inviteCode.value.orEmpty()
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (code.isBlank() || clipboard == null) {
                showCopySnackbar(R.string.invite_friends_copy_failed)
                return@setOnClickListener
            }

            try {
                val clip = ClipData.newPlainText(getString(R.string.invite_friends_code_label), code)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
                clipboard.setPrimaryClip(clip)
            } catch (_: Exception) {
                showCopySnackbar(R.string.invite_friends_copy_failed)
                return@setOnClickListener
            }

            binding.btnCopyCode.isEnabled = false
            binding.btnCopyCode.setText(R.string.invite_friends_btn_copied)
            binding.btnCopyCode.icon = null
            showCopySnackbar(R.string.invite_friends_copy_success)
            copyButtonResetRunnable?.let(binding.btnCopyCode::removeCallbacks)
            copyButtonResetRunnable = Runnable {
                binding.btnCopyCode.setText(R.string.invite_friends_btn_copy)
                binding.btnCopyCode.setIconResource(R.drawable.ic_invite_copy)
                binding.btnCopyCode.isEnabled = true
                copyButtonResetRunnable = null
            }.also {
                binding.btnCopyCode.postDelayed(it, COPY_FEEDBACK_DURATION_MS)
            }
        }

        // Chia sẻ lời mời qua Android Share Intent
        binding.btnShareInvite.setOnClickListener {
            val shareText = viewModel.shareContent.value.orEmpty()
            if (shareText.isNotBlank()) {
                val sendIntent = Intent().apply {
                    action = Intent.ACTION_SEND
                    putExtra(Intent.EXTRA_TEXT, shareText)
                    type = "text/plain"
                }
                val shareIntent = Intent.createChooser(
                    sendIntent,
                    getString(R.string.invite_friends_share_chooser_title)
                )
                startActivity(shareIntent)
            }
        }

        // Keep menu selection available to the current host or accepted guest.
        binding.btnAddMyDishes.setOnClickListener {
            showAddDishDialog()
        }
    }

    private fun showCopySnackbar(messageRes: Int) {
        Snackbar.make(binding.root, getString(messageRes), Snackbar.LENGTH_SHORT)
            .setAnchorView(binding.btnCopyCode)
            .show()
    }

    private fun setupRecyclerView() {
        guestAdapter = InviteGuestAdapter()
        binding.rvGuests.apply {
            layoutManager = LinearLayoutManager(this@InviteFriendsActivity)
            adapter = guestAdapter
        }
    }

    private fun showEnterCodeDialog() {
        AppDialog.input(
            context = this,
            title = getString(R.string.invite_join_dialog_title),
            hint = getString(R.string.invite_join_dialog_hint),
            positiveText = getString(R.string.invite_join_dialog_btn_join),
            negativeText = getString(R.string.split_bill_dialog_btn_cancel),
            onSubmit = { code ->
                handleIncomingCode(code)
            }
        )
    }

    private fun handleIncomingCode(code: String) {
        if (FirebaseAuth.getInstance().currentUser == null) {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PENDING_CODE, code)
                .apply()

            SnackbarHelper.showError(binding.root, getString(R.string.invite_join_error_not_logged_in))
            startActivity(Intent(this, LoginActivity::class.java))
            return
        }

        binding.llLoadingState.visibility = View.VISIBLE
        viewModel.findAndValidateInviteCode(code) { booking, restaurant, errorMsg ->
            binding.llLoadingState.visibility = View.GONE

            if (booking != null && (errorMsg == "ALREADY_ACCEPTED" || errorMsg == "SELF_INVITE")) {
                currentBookingId = booking.id
                currentRestaurantId = booking.restaurantId
                viewModel.initialize(booking.id, booking.restaurantId)
                return@findAndValidateInviteCode
            }

            if (errorMsg != null) {
                if (isProfileCodeEntry) {
                    Snackbar.make(binding.root, errorMsg, Snackbar.LENGTH_LONG)
                        .addCallback(object : Snackbar.Callback() {
                            override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                                finish()
                            }
                        })
                        .show()
                } else {
                    SnackbarHelper.show(binding.root, errorMsg)
                }
                return@findAndValidateInviteCode
            }

            if (booking != null) {
                showConfirmJoinDialog(booking, restaurant)
            }
        }
    }

    private fun showConfirmJoinDialog(booking: Booking, restaurant: Restaurant?) {
        val resName = restaurant?.name ?: getString(R.string.invite_restaurant_fallback)
        val time = booking.time
        val date = booking.date
        val maxGuests = if (booking.guests > 0) booking.guests else 2L
        viewModel.getInviteConfirmationDetails(booking) { hostName, emptySeats ->
            val hostLine = if (hostName.isBlank()) getString(R.string.invite_host_label)
            else getString(R.string.invite_join_host_name_format, hostName)
            val info = getString(
                R.string.invite_join_confirm_info_format,
                resName,
                time,
                date,
                hostLine,
                emptySeats,
                maxGuests
            )
            AppDialog.confirm(
                context = this,
                title = getString(R.string.invite_join_confirm_title),
                message = info,
                positiveText = getString(R.string.invite_join_btn_accept),
                negativeText = getString(R.string.invite_join_btn_decline),
                destructive = false,
                onPositive = {
                    binding.llLoadingState.visibility = View.VISIBLE
                    viewModel.acceptInvite(booking) { success, err ->
                        binding.llLoadingState.visibility = View.GONE
                        if (success) {
                            currentBookingId = booking.id
                            currentRestaurantId = booking.restaurantId
                            viewModel.initialize(booking.id, booking.restaurantId)
                            AppDialog.success(this, message = getString(R.string.invite_join_success))
                        } else {
                            SnackbarHelper.show(binding.root, err ?: getString(R.string.state_error))
                        }
                    }
                },
                onNegative = {
                    if (isProfileCodeEntry) {
                        finish()
                    } else {
                        viewModel.declineInvite(booking.id) { success, _ ->
                            if (success) {
                                SnackbarHelper.showSuccess(binding.root, getString(R.string.invite_decline_success))
                            }
                        }
                    }
                }
            )
        }
    }

    private fun showAddDishDialog() {
        val resId = viewModel.restaurant.value?.id ?: currentRestaurantId
        if (resId.isBlank()) {
            SnackbarHelper.show(binding.root, "Chưa xác định được nhà hàng.")
            return
        }

        binding.llLoadingState.visibility = View.VISIBLE
        orderRepository.getMenuItems(resId) { result ->
            binding.llLoadingState.visibility = View.GONE
            result.onSuccess { menuItems ->
                val availableItems = menuItems.filter { it.available }
                if (availableItems.isEmpty()) {
                    SnackbarHelper.show(binding.root, "Nhà hàng chưa có món ăn trong thực đơn.")
                    return@onSuccess
                }
                showMenuSheet(availableItems)
            }.onFailure { err ->
                SnackbarHelper.show(binding.root, err.message ?: getString(R.string.state_error))
            }
        }
    }

    private fun showMenuSheet(menuItems: List<MenuItem>) {
        val sheetBinding = SheetInviteMenuBinding.inflate(layoutInflater)
        val sheet = BottomSheetDialog(this)
        sheet.setContentView(sheetBinding.root)

        val menuAdapter = InviteMenuAdapter { quantity, subtotal ->
            sheetBinding.tvSubtotal.text = formatMoney(subtotal)
            sheetBinding.btnAddToBooking.isEnabled = quantity > 0L
        }
        sheetBinding.rvMenuItems.layoutManager = LinearLayoutManager(this)
        sheetBinding.rvMenuItems.adapter = menuAdapter
        menuAdapter.submitList(menuItems)

        sheetBinding.btnAddToBooking.setOnClickListener {
            val selectedItems = menuAdapter.selectedItems()
            if (selectedItems.isEmpty()) return@setOnClickListener
            sheetBinding.btnAddToBooking.isEnabled = false
            addSelectedItems(sheet, selectedItems)
        }
        sheet.setOnShowListener {
            sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            sheet.behavior.skipCollapsed = true
        }
        sheet.show()
    }

    private fun addSelectedItems(
        sheet: BottomSheetDialog,
        selectedItems: List<Pair<MenuItem, Long>>,
        index: Int = 0,
        addedQuantity: Long = 0L
    ) {
        if (index >= selectedItems.size) {
            sheet.dismiss()
            SnackbarHelper.show(
                binding.root,
                getString(R.string.invite_menu_added_format, addedQuantity)
            )
            return
        }

        val (menuItem, quantity) = selectedItems[index]
        viewModel.addMyOrderItem(menuItem, quantity) { success, error ->
            if (success) {
                addSelectedItems(sheet, selectedItems, index + 1, addedQuantity + quantity)
            } else {
                sheet.dismiss()
                SnackbarHelper.show(binding.root, error ?: getString(R.string.state_error))
            }
        }
    }

    private fun observeViewModel() {
        viewModel.booking.observe(this) { b ->
            if (b != null) {
                binding.tvBookingDateTime.text = getString(R.string.invite_booking_datetime_format, b.time, b.date)
                binding.tvBookingGuestsLimit.text = getString(R.string.invite_guests_limit_format, b.guests)
                binding.tvBookingTable.visibility = View.GONE
                val isHost = b.userId == viewModel.currentUserId
                val canInvite = b.status !in setOf("PENDING", "PAID", "COMPLETED", "CANCELLED", "EXPIRED", "REJECTED", "NO_SHOW")
                binding.cardInviteCode.visibility = if (isHost && canInvite) View.VISIBLE else View.GONE
                binding.llInviteActions.visibility = if (canInvite) View.VISIBLE else View.GONE
                binding.btnAddMyDishes.setText(
                    if (isHost) R.string.invite_friends_btn_choose_dish
                    else R.string.invite_friends_btn_choose_my_dish
                )
                binding.tvParticipantsHeader.text = getString(
                    R.string.invite_friends_participants_title,
                    viewModel.guests.value.orEmpty().count { it.status == "accepted" } + 1,
                    b.guests
                )
            }
        }

        viewModel.bookingTable.observe(this) { table ->
            if (table == null || table.name.isBlank()) {
                binding.tvBookingTable.visibility = View.GONE
            } else {
                val location = when (table.type.lowercase()) {
                    "room" -> getString(
                        R.string.invite_room_name_format,
                        table.name.removePrefix(getString(R.string.invite_room_prefix)).trimStart()
                    )
                    else -> getString(
                        R.string.invite_table_name_format,
                        table.name.removePrefix(getString(R.string.invite_table_prefix)).trimStart()
                    )
                }
                binding.tvBookingTable.text = getString(R.string.invite_booking_location_format, location, table.floor)
                binding.tvBookingTable.visibility = View.VISIBLE
            }
        }

        viewModel.restaurant.observe(this) { res ->
            if (res != null) {
                binding.tvRestaurantName.text = res.name
            }
        }

        viewModel.inviteCode.observe(this) { code ->
            binding.tvInviteCode.text = code
        }

        viewModel.guests.observe(this) { list ->
            guestAdapter.submitList(list)
        }

        viewModel.participantsCountText.observe(this) { countText ->
                binding.tvParticipantsHeader.text = getString(R.string.invite_friends_participants_dynamic_format, countText)
        }

        viewModel.isLoading.observe(this) { loading ->
            binding.llLoadingState.visibility = if (loading) View.VISIBLE else View.GONE
        }

        viewModel.errorMessage.observe(this) { err ->
            if (!err.isNullOrBlank()) {
                SnackbarHelper.show(binding.root, err)
            }
        }
    }
}
