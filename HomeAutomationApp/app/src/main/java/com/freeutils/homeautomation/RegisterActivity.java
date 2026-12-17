package com.freeutils.homeautomation;

import android.os.Bundle;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.freeutils.homeautomation.network.ApiCallback;
import com.freeutils.homeautomation.repository.AuthRepository;
import com.freeutils.homeautomation.util.EdgeToEdgeHelper;
import com.freeutils.homeautomation.util.SessionManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

public class RegisterActivity extends AppCompatActivity {

    private TextInputEditText inputName;
    private TextInputEditText inputPhone;
    private TextInputEditText inputEmail;
    private TextInputEditText inputPassword;
    private TextInputEditText inputConfirmPassword;
    private View progress;
    private MaterialButton btnRegister;
    private AuthRepository authRepository;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_register);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.registerRoot));

        authRepository = new AuthRepository(new SessionManager(this));
        inputName = findViewById(R.id.inputName);
        inputPhone = findViewById(R.id.inputPhone);
        inputEmail = findViewById(R.id.inputEmail);
        inputPassword = findViewById(R.id.inputPassword);
        inputConfirmPassword = findViewById(R.id.inputConfirmPassword);
        progress = findViewById(R.id.progress);
        btnRegister = findViewById(R.id.btnRegister);
        MaterialButton btnGoLogin = findViewById(R.id.btnGoLogin);

        btnRegister.setOnClickListener(v -> attemptRegister());
        btnGoLogin.setOnClickListener(v -> finish());
    }

    private void attemptRegister() {
        String name = textOf(inputName);
        String phone = textOf(inputPhone);
        String email = textOf(inputEmail);
        String password = textOf(inputPassword);
        String confirmPassword = textOf(inputConfirmPassword);

        if (TextUtils.isEmpty(name)) { inputName.setError("Name is required"); inputName.requestFocus(); return; }
        if (TextUtils.isEmpty(phone)) { inputPhone.setError("Phone number is required"); inputPhone.requestFocus(); return; }
        if (!phone.matches("^[0-9]{10,15}$")) { inputPhone.setError("Enter a valid 10-15 digit phone number"); inputPhone.requestFocus(); return; }
        if (TextUtils.isEmpty(email)) { inputEmail.setError("Email is required"); inputEmail.requestFocus(); return; }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) { inputEmail.setError("Enter a valid email address"); inputEmail.requestFocus(); return; }
        if (TextUtils.isEmpty(password)) { inputPassword.setError("Password is required"); inputPassword.requestFocus(); return; }
        if (password.length() < 6) { inputPassword.setError("Password must be at least 6 characters"); inputPassword.requestFocus(); return; }
        if (TextUtils.isEmpty(confirmPassword)) { inputConfirmPassword.setError("Confirm password is required"); inputConfirmPassword.requestFocus(); return; }
        if (!password.equals(confirmPassword)) { inputConfirmPassword.setError("Passwords do not match"); inputConfirmPassword.requestFocus(); return; }

        setLoading(true);
        authRepository.register(name, phone, email, password, new ApiCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                setLoading(false);
                Toast.makeText(RegisterActivity.this, "Registration successful. Please login.", Toast.LENGTH_LONG).show();
                finish();
            }

            @Override
            public void onError(String message) {
                setLoading(false);
                Toast.makeText(RegisterActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setLoading(boolean loading) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnRegister.setEnabled(!loading);
    }

    private String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString().trim();
    }
}
