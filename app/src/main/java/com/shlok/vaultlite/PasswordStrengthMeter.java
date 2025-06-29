package com.shlok.vaultlite;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

public final class PasswordStrengthMeter {

    private PasswordStrengthMeter() {}

    public enum Strength {
        TOO_SHORT ("Too short",    0,  Color.GRAY),
        WEAK      ("Weak",        25,  0xFFE57373),   // light‑red
        MEDIUM    ("Medium",      50,  0xFFFFB74D),   // orange
        STRONG    ("Strong",      75,  0xFF81C784),   // light‑green
        VERY_STRONG("Very strong",100, 0xFF4CAF50);   // dark‑green

        public final String label;
        public final int    progress;
        public final int    color;

        Strength(String label, int progress, int color) {
            this.label = label;
            this.progress = progress;
            this.color = color;
        }
    }

    public static Strength evaluate(String pwd) {
        if (pwd == null) pwd = "";

        int len = pwd.length();
        boolean lower  = pwd.matches(".*[a-z].*");
        boolean upper  = pwd.matches(".*[A-Z].*");
        boolean digit  = pwd.matches(".*\\d.*");
        boolean symbol = pwd.matches(".*[^a-zA-Z0-9].*");

        int score = 0;
        if (len >= 8)  score++;          // length points
        if (len >= 12) score++;
        if (lower && upper) score++;     // mixed case
        if (digit)       score++;        // digit
        if (symbol)      score++;        // symbol

        switch (score) {
            case 0:               return Strength.TOO_SHORT;
            case 1: case 2:       return Strength.WEAK;
            case 3:               return Strength.MEDIUM;
            case 4:               return Strength.STRONG;
            default:              return Strength.VERY_STRONG;
        }
    }

    public static TextWatcher attach(EditText input,
                                     ProgressBar bar,
                                     TextView label) {

        TextWatcher tw = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int i, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int i, int b, int c) {}

            @Override public void afterTextChanged(Editable s) {
                Strength strength = evaluate(s.toString());

                if (bar != null) {
                    bar.setProgress(strength.progress);
                    bar.setProgressTintList(ColorStateList.valueOf(strength.color));
                }
                if (label != null) {
                    label.setText(strength.label);
                    label.setTextColor(strength.color);
                }
            }
        };

        input.addTextChangedListener(tw);
        tw.afterTextChanged(input.getText());
        return tw;
    }
}
