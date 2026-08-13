package com.plestar.wheresapp.wear;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;

public class WearDialogHelper {

    public static void showWearDialog(Context context, String title, String message, String posBtn, String negBtn, Runnable onPos, Runnable onNeg) {
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_wear_alert, null);
        AlertDialog dialog = new AlertDialog.Builder(context, R.style.WearAlertDialogTheme)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        TextView tvTitle = dialogView.findViewById(R.id.dialogTitle);
        TextView tvMsg = dialogView.findViewById(R.id.dialogMessage);
        Button btnPos = dialogView.findViewById(R.id.btnPositive);
        Button btnNeg = dialogView.findViewById(R.id.btnNegative);

        tvTitle.setText(title);
        tvMsg.setText(message);
        btnPos.setText(posBtn != null ? posBtn : "OK");
        
        if (negBtn == null) {
            btnNeg.setVisibility(View.GONE);
        } else {
            btnNeg.setText(negBtn);
            btnNeg.setOnClickListener(v -> {
                if (onNeg != null) onNeg.run();
                dialog.dismiss();
            });
        }

        btnPos.setOnClickListener(v -> {
            if (onPos != null) onPos.run();
            dialog.dismiss();
        });

        dialog.show();
    }
}
