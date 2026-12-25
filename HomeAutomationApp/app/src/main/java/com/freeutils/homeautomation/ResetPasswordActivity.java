package com.freeutils.homeautomation;

import android.content.Intent;
import android.net.Uri;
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

public class ResetPasswordActivity extends AppCompatActivity {

    private TextInputEditText inputNewPassword;
    private TextInputEditText inputConfirmPassword;
    private View progress;
    private MaterialButton btnResetPassword;
    private AuthRepository authRepository;
    private String resetToken;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reset_password);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.resetPasswordRoot));

        authRepository = new AuthRepository(new SessionManager(this));
        inputNewPassword = findViewById(R.id.inputNewPassword);
        inputConfirmPassword = findViewById(R.id.inputConfirmPassword);
        progress = findViewById(R.id.progress);
        btnResetPassword = findViewById(R.id.btnResetPassword);

        resetToken = extractToken(getIntent());
        if (TextUtils.isEmpty(resetToken)) {
            Toast.makeText(this, R.string.invalid_reset_link, Toast.LENGTH_LONG).show();
            goToLogin();
            return;
        }

        btnResetPassword.setOnClickListener(v -> submit());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String token = extractToken(intent);
        if (!TextUtils.isEmpty(token)) {
            resetToken = token;
        }
    }

    private void submit() {
        String newPassword = textOf(inputNewPassword);
        String confirm = textOf(inputConfirmPassword);

        if (TextUtils.isEmpty(newPassword)) {
            inputNewPassword.setError("New password is required");
            inputNewPassword.requestFocus();
            return;
        }
        if (newPassword.length() < 8) {
            inputNewPassword.setError("Password must be at least 8 characters");
            inputNewPassword.requestFocus();
            return;
        }
        if (!newPassword.matches(".*[A-Za-z].*") || !newPassword.matches(".*\\d.*")) {
            inputNewPassword.setError("Password must contain a letter and a number");
            inputNewPassword.requestFocus();
            return;
        }
        if (TextUtils.isEmpty(confirm)) {
            inputConfirmPassword.setError("Confirm password is required");
            inputConfirmPassword.requestFocus();
            return;
        }
        if (!newPassword.equals(confirm)) {
            inputConfirmPassword.setError("Passwords do not match");
            inputConfirmPassword.requestFocus();
            return;
        }

        setLoading(true);
        authRepository.resetPassword(resetToken, newPassword, confirm, new ApiCallback<String>() {
            @Override
            public void onSuccess(String message) {
                setLoading(false);
                Toast.makeText(ResetPasswordActivity.this, message, Toast.LENGTH_LONG).show();
                goToLogin();
            }

            @Override
            public void onError(String message) {
                setLoading(false);
                Toast.makeText(ResetPasswordActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private String extractToken(Intent intent) {
        if (intent == null) return null;
        Uri data = intent.getData();
        if (data == null) return null;
        String token = data.getQueryParameter("token");
        if (token == null) return null;
        token = token.trim();
        return token.isEmpty() ? null : token;
    }

    private void setLoading(boolean loading) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnResetPassword.setEnabled(!loading);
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
