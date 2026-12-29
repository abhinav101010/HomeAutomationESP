package com.freeutils.homeautomation;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.util.EdgeToEdgeHelper;
import com.freeutils.homeautomation.util.PinManager;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

public class DeleteAccountActivity extends AppCompatActivity {

    private TextInputLayout passwordLayout;
    private TextInputEditText inputPassword;
    private MaterialCheckBox checkboxConfirm;
    private MaterialButton btnDeleteAccount;
    private View progress;
    private SessionManager sessionManager;
    private AuthRepository authRepository;
    private boolean isDeleting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sessionManager = new SessionManager(this);
        if (!sessionManager.isLoggedIn()) {
            goToLogin();
            return;
        }

        setContentView(R.layout.activity_delete_account);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        EdgeToEdgeHelper.applyWithToolbar(this, findViewById(R.id.deleteAccountRoot), toolbar);
        toolbar.setNavigationOnClickListener(v -> {
            if (!isDeleting) finish();
        });

        passwordLayout = findViewById(R.id.passwordLayout);
        inputPassword = findViewById(R.id.inputDeletePassword);
        checkboxConfirm = findViewById(R.id.checkboxDeleteConfirm);
        btnDeleteAccount = findViewById(R.id.btnDeleteAccount);
        progress = findViewById(R.id.progress);

        authRepository = new AuthRepository(sessionManager);

        btnDeleteAccount.setOnClickListener(v -> onDeleteButtonClicked());
        inputPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE && !isDeleting) {
                onDeleteButtonClicked();
                return true;
            }
            return false;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // Keep screen open until an in-flight delete finishes so local cleanup is deterministic.
                if (!isDeleting) {
                    finish();
                }
            }
        });
    }

    private void onDeleteButtonClicked() {
        if (isDeleting) return;
        passwordLayout.setError(null);
        checkboxConfirm.setError(null);

        String password = rawPassword();
        if (TextUtils.isEmpty(password)) {
            passwordLayout.setError(getString(R.string.delete_account_password_required));
            inputPassword.requestFocus();
            return;
        }
        if (!checkboxConfirm.isChecked()) {
            checkboxConfirm.setError(getString(R.string.delete_account_checkbox_required));
            checkboxConfirm.requestFocus();
            Toast.makeText(this, R.string.delete_account_checkbox_required, Toast.LENGTH_SHORT).show();
            return;
        }

        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_account_confirm_title)
                .setMessage(R.string.delete_account_confirm_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete_account, (d, which) -> performDelete(password))
                .create();
        dialog.setOnShowListener(d -> {
            android.widget.Button positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            if (positive != null) {
                positive.setTextColor(ContextCompat.getColor(this, R.color.chip_offline_bg));
            }
        });
        dialog.show();
    }

    private void performDelete(String password) {
        if (isDeleting) return;
        isDeleting = true;
        setLoading(true);

        authRepository.deleteAccount(password, new ApiCallback<String>() {
            @Override
            public void onSuccess(String message) {
                // Only after confirmed server success: clear session, pins and local account state.
                inputPassword.setText("");
                sessionManager.clear();
                new PinManager(getApplicationContext()).clearAll();

                String toastMessage = (message == null || message.trim().isEmpty())
                        ? getString(R.string.delete_account_default_success) : message;
                Toast.makeText(getApplicationContext(), toastMessage, Toast.LENGTH_LONG).show();
                goToLogin();
            }

            @Override
            public void onError(String message) {
                isDeleting = false;
                if (isFinishing() || isDestroyed()) return;
                setLoading(false);
                inputPassword.setText("");
                passwordLayout.setError(message);
                inputPassword.requestFocus();
                Toast.makeText(DeleteAccountActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setLoading(boolean loading) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnDeleteAccount.setEnabled(!loading);
        inputPassword.setEnabled(!loading);
        passwordLayout.setEnabled(!loading);
        checkboxConfirm.setEnabled(!loading);
    }

    private String rawPassword() {
        // Do not trim passwords: password hashes match the exact entered string.
        return inputPassword.getText() == null ? "" : inputPassword.getText().toString();
    }

    private void goToLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
