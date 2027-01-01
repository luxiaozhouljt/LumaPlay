package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.databinding.DialogInputSubsriptionBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class SubsciptionDialog {

    public interface OnSubsciptionListener {
        void onConfirm(SubsciptionDialog dialog, String name, String url, boolean check);
        void chooseLocal(SubsciptionDialog dialog);
        void cancelImport(SubsciptionDialog dialog);
    }

    private final AlertDialog dialog;
    private final OnSubsciptionListener listener;
    private final DialogInputSubsriptionBinding binding;

    public SubsciptionDialog(@NonNull Context context, String defaultName, OnSubsciptionListener listener) {
        this.listener = listener;
        binding = DialogInputSubsriptionBinding.inflate(LayoutInflater.from(context));
        dialog = new MaterialAlertDialogBuilder(context).setView(binding.getRoot()).create();
        dialog.setOnDismissListener(d -> listener.cancelImport(this));
        ViewCompat.setAccessibilityHeading(binding.tvTitle, true);
        binding.etName.setText(defaultName);
        binding.etUrl.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            submit();
            return true;
        });
        binding.etName.setSelection(binding.etName.length());
        binding.btnCancel.setOnClickListener(v -> dismiss());
        binding.btnConfirm.setOnClickListener(view -> submit());
        binding.tvLocal.setOnClickListener(view -> {
            binding.nameInput.setError(null);
            binding.urlInput.setError(null);
            hideKeyboard();
            listener.chooseLocal(this);
        });
    }

    public void show() {
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
    }

    public boolean isShow() {
        return dialog.isShowing();
    }

    public void dismiss() {
        dialog.dismiss();
    }

    private void hideKeyboard() {
        if (dialog.getWindow() != null) {
            WindowCompat.getInsetsController(dialog.getWindow(), binding.getRoot())
                    .hide(WindowInsetsCompat.Type.ime());
        }
    }

    public String getSubscriptionName() {
        return binding.etName.getText().toString();
    }

    public boolean isUseChecked() {
        return binding.cbCheck.isChecked();
    }

    private void submit() {
        if (!binding.btnConfirm.isEnabled()) return;
        hideKeyboard();
        binding.nameInput.setError(null);
        binding.urlInput.setError(null);
        listener.onConfirm(this, getSubscriptionName(), binding.etUrl.getText().toString(), isUseChecked());
    }

    public void submitChoice(String name, String url) {
        if (!isShow()) return;
        binding.etName.setText(name);
        binding.etUrl.setText(url);
        submit();
    }

    public void setChecking(boolean checking) {
        binding.btnConfirm.setEnabled(!checking);
        binding.btnConfirm.setText(checking ? R.string.sub39_checking : R.string.sub39_add);
        binding.etName.setEnabled(!checking);
        binding.etUrl.setEnabled(!checking);
        binding.cbCheck.setEnabled(!checking);
        binding.tvLocal.setEnabled(!checking);
    }

    public void showNameError(String message) {
        binding.nameInput.setError(message);
        binding.etName.requestFocus();
        binding.nameInput.post(() -> binding.formScroll.smoothScrollTo(0, binding.nameInput.getTop()));
    }

    public void showUrlError(String message) {
        binding.urlInput.setError(message);
        binding.etUrl.requestFocus();
        binding.urlInput.post(() -> binding.formScroll.smoothScrollTo(0, binding.urlInput.getTop()));
    }
}
