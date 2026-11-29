package com.ute.quanlydatban.ui.customer.profile

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.ViewModelProvider
import java.text.SimpleDateFormat
import java.util.Locale
import com.google.firebase.auth.FirebaseAuth
import com.ute.quanlydatban.R
import com.ute.quanlydatban.databinding.ActivityEditProfileBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.viewmodel.ProfileViewModel

class EditProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityEditProfileBinding

    private val viewModel by lazy {
        ViewModelProvider(this, ProfileViewModel.Factory())[ProfileViewModel::class.java]
    }

    private var selectedImageUri: Uri? = null

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedImageUri = uri
            binding.ivAvatar.setImageURI(uri)
            binding.ivAvatar.visibility = View.VISIBLE
            binding.tvAvatarInitial.visibility = View.GONE
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEditProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val statusBarInset = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val bottomInset = maxOf(
                insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            )
            binding.llHeader.updatePadding(
                top = statusBarInset + resources.getDimensionPixelSize(R.dimen.profile_header_padding_top)
            )
            binding.llNavBottom.updatePadding(bottom = bottomInset)
            insets
        }

        if (FirebaseAuth.getInstance().currentUser == null) {
            finish()
            return
        }

        setupUI()
        observeViewModel()

        viewModel.loadProfile()
    }

    private fun setupUI() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.tvChangeAvatar.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        binding.flAvatarContainer.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }
        binding.flAvatarBadge.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        binding.etFullName.doAfterTextChanged { editable ->
            binding.etFullName.error = null
            val name = editable?.toString().orEmpty().trim()
            binding.tvAvatarName.text = name
        }
        binding.etPhone.doAfterTextChanged { binding.etPhone.error = null }
        binding.etBirthDate.doAfterTextChanged { binding.etBirthDate.error = null }

        binding.btnSave.setOnClickListener {
            val name = binding.etFullName.text?.toString().orEmpty().trim()
            val phone = binding.etPhone.text?.toString().orEmpty().trim()
            val birthDate = binding.etBirthDate.text?.toString().orEmpty().trim()

            var hasError = false
            if (name.isBlank()) {
                binding.etFullName.error = getString(R.string.profile_edit_error_name_empty)
                hasError = true
            }

            if (!phone.matches(Regex("^0\\d{9}$"))) {
                binding.etPhone.error = getString(R.string.profile_edit_error_phone_invalid)
                hasError = true
            }

            if (birthDate.isNotEmpty() && !isValidBirthDate(birthDate)) {
                binding.etBirthDate.error = getString(R.string.profile_edit_error_birth_date_invalid)
                hasError = true
            }

            if (!hasError) {
                val currentAvatarUrl = viewModel.user.value?.avatarUrl.orEmpty()
                val finalAvatarUrl = selectedImageUri?.toString() ?: currentAvatarUrl
                viewModel.updateProfile(name, phone, birthDate, finalAvatarUrl)
            }
        }
    }

    private fun isValidBirthDate(value: String): Boolean {
        if (!value.matches(Regex("\\d{2}/\\d{2}/\\d{4}"))) return false
        val formatter = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).apply {
            isLenient = false
        }
        val parsedDate = runCatching { formatter.parse(value) }.getOrNull() ?: return false
        return formatter.format(parsedDate) == value
    }

    private fun observeViewModel() {
        viewModel.isLoading.observe(this) { loading ->
            binding.btnSave.isEnabled = !loading
            if (loading) {
                UiStateHelper.showLoading(binding.layoutStates.root)
            } else {
                UiStateHelper.hideAll(binding.layoutStates.root)
            }
        }

        viewModel.user.observe(this) { user ->
            if (user != null && binding.etFullName.text.isNullOrEmpty()) {
                binding.etFullName.setText(user.name)
                binding.etEmail.setText(user.email)
                binding.etPhone.setText(user.phone)
                binding.etBirthDate.setText(user.birthDate)
                binding.tvAvatarName.text = user.name

                if (selectedImageUri != null) {
                    binding.ivAvatar.setImageURI(selectedImageUri)
                    binding.ivAvatar.visibility = View.VISIBLE
                    binding.tvAvatarInitial.visibility = View.GONE
                } else if (user.avatarUrl.isNotBlank()) {
                    try {
                        binding.ivAvatar.setImageURI(Uri.parse(user.avatarUrl))
                        binding.ivAvatar.visibility = View.VISIBLE
                        binding.tvAvatarInitial.visibility = View.GONE
                    } catch (e: Exception) {
                        binding.ivAvatar.visibility = View.GONE
                        binding.tvAvatarInitial.visibility = View.VISIBLE
                        binding.tvAvatarInitial.text = user.name.firstOrNull()?.toString()?.uppercase()
                            ?: getString(R.string.profile_edit_avatar_initial_fallback)
                    }
                } else {
                    binding.ivAvatar.visibility = View.GONE
                    binding.tvAvatarInitial.visibility = View.VISIBLE
                    binding.tvAvatarInitial.text = user.name.firstOrNull()?.toString()?.uppercase()
                        ?: getString(R.string.profile_edit_avatar_initial_fallback)
                }
            }
        }

        viewModel.saveSuccess.observe(this) { success ->
            if (success) {
                SnackbarHelper.show(binding.root, getString(R.string.profile_edit_save_success))
                viewModel.clearMessages()
                finish()
            }
        }

        viewModel.errorMessage.observe(this) { err ->
            if (err != null) {
                SnackbarHelper.show(binding.root, err)
                viewModel.clearMessages()
            }
        }
    }
}
