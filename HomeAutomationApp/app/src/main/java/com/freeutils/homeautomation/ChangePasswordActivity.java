package com.freeutils.homeautomation;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.util.EdgeToEdgeHelper;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

public class ChangePasswordActivity extends AppCompatActivity {

    private TextInputEditText inputCurrentPassword;
    private TextInputEditText inputNewPassword;
    private TextInputEditText inputConfirmPassword;
    private View progress;
    private MaterialButton btnChangePassword;
    private AuthRepository authRepository;
    private SessionManager sessionManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sessionManager = new SessionManager(this);
        if (!sessionManager.isLoggedIn()) {
            goToLogin();
            return;
        }

        setContentView(R.layout.activity_change_password);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.changePasswordRoot));

        authRepository = new AuthRepository(sessionManager);
        inputCurrentPassword = findViewById(R.id.inputCurrentPassword);
        inputNewPassword = findViewById(R.id.inputNewPassword);
        inputConfirmPassword = findViewById(R.id.inputConfirmPassword);
        progress = findViewById(R.id.progress);
        btnChangePassword = findViewById(R.id.btnChangePassword);

        btnChangePassword.setOnClickListener(v -> submit());
    }

    private void submit() {
        String current = textOf(inputCurrentPassword);
        String next = textOf(inputNewPassword);
        String confirm = textOf(inputConfirmPassword);

        if (TextUtils.isEmpty(current)) {
            inputCurrentPassword.setError("Current password is required");
            inputCurrentPassword.requestFocus();
            return;
        }
        if (TextUtils.isEmpty(next)) {
            inputNewPassword.setError("New password is required");
            inputNewPassword.requestFocus();
            return;
        }
        if (next.length() < 8) {
            inputNewPassword.setError("Password must be at least 8 characters");
            inputNewPassword.requestFocus();
            return;
        }
        if (!next.matches(".*[A-Za-z].*") || !next.matches(".*\\d.*")) {
            inputNewPassword.setError("Password must contain a letter and a number");
            inputNewPassword.requestFocus();
            return;
        }
        if (next.equals(current)) {
            inputNewPassword.setError("New password must be different from current password");
            inputNewPassword.requestFocus();
            return;
        }
        if (TextUtils.isEmpty(confirm)) {
            inputConfirmPassword.setError("Confirm password is required");
            inputConfirmPassword.requestFocus();
            return;
        }
        if (!next.equals(confirm)) {
            inputConfirmPassword.setError("Passwords do not match");
            inputConfirmPassword.requestFocus();
            return;
        }

        setLoading(true);
        authRepository.changePassword(current, next, confirm, new ApiCallback<String>() {
            @Override
            public void onSuccess(String message) {
                setLoading(false);
                // Server increments token version (invalidates existing JWTs). Clear local session too.
                sessionManager.clear();
                Toast.makeText(ChangePasswordActivity.this, message, Toast.LENGTH_LONG).show();
                goToLogin();
            }

            @Override
            public void onError(String message) {
                setLoading(false);
                Toast.makeText(ChangePasswordActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setLoading(boolean loading) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnChangePassword.setEnabled(!loading);
        inputCurrentPassword.setEnabled(!loading);
        inputNewPassword.setEnabled(!loading);
        inputConfirmPassword.setEnabled(!loading);
    }

    private void goToLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }
}
