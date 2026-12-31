package com.controle;

import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Teclado de teclas grandes, para acertar com a mão no ar. */
public class BigKeyboard extends InputMethodService {
    private static final int BLOCKS = 0, LETTERS = 1, NUMBERS = 2, ACCENTS = 3;
    private static final String[] GROUPS = {"abc", "def", "ghi", "jkl", "mno", "pqr", "stu", "vwx", "yz.,?!"};

    private LinearLayout box;
    private int page = BLOCKS, home = BLOCKS;
    private String open; // bloco aberto
    private boolean shift;

    @Override public View onCreateInputView() {
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(0xFF111418);
        draw();
        return box;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        int kind = info.inputType & InputType.TYPE_MASK_CLASS;
        page = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE ? NUMBERS : home;
        open = null;
        shift = false;
        draw();
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    private void draw() {
        if (box == null) return;
        box.removeAllViews();
        float share = getResources().getDisplayMetrics().heightPixels
                > getResources().getDisplayMetrics().widthPixels ? 0.52f : 0.62f;
        int rowHeight = (int) (getResources().getDisplayMetrics().heightPixels * share / 4);

        if (open != null) { // letras do bloco, bem grandes
            LinearLayout row = row(rowHeight * 3);
            for (char c : open.toCharArray()) letter(row, String.valueOf(c), 44);
            row = row(rowHeight);
            key(row, "⬅ Voltar", 1, 24, () -> { open = null; draw(); });
            return;
        }
        if (page == BLOCKS) {
            for (int r = 0; r < 3; r++) {
                LinearLayout row = row(rowHeight);
                for (int c = 0; c < 3; c++) {
                    String group = GROUPS[r * 3 + c];
                    key(row, up(group), 1, group.length() > 3 ? 22 : 30, () -> { open = group; draw(); });
                }
            }
        } else {
            String[] rows = page == LETTERS ? new String[]{"qwertyuiop", "asdfghjkl", "zxcvbnm,."}
                    : page == NUMBERS ? new String[]{"12345", "67890", "@#-+?!"}
                    : new String[]{"áàâãé", "êíóôõ", "úç:()"};
            for (String letters : rows) {
                LinearLayout row = row(rowHeight);
                for (char c : letters.toCharArray()) letter(row, String.valueOf(c), 26);
            }
        }
        LinearLayout row = row(rowHeight);
        key(row, "⇧", 1, 26, () -> { shift = !shift; draw(); });
        key(row, page == NUMBERS ? "ABC" : "123", 1, 20, () -> go(page == NUMBERS ? home : NUMBERS));
        key(row, page == ACCENTS ? "ABC" : "áç", 1, 20, () -> go(page == ACCENTS ? home : ACCENTS));
        key(row, "espaço", 2, 18, () -> type(" "));
        key(row, "⌫", 1.3f, 28, () -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL));
        key(row, "↵", 1, 28, this::enter);
        // troca entre blocos e teclado completo, ou volta para o teclado normal
        LinearLayout extra = row(rowHeight / 2);
        key(extra, home == BLOCKS ? "Teclado completo" : "Teclado em blocos", 1, 16, () -> {
            home = home == BLOCKS ? LETTERS : BLOCKS;
            go(home);
        });
        key(extra, "Trocar teclado", 1, 16,
                () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
    }

    private void go(int to) {
        page = to;
        draw();
    }

    private String up(String s) { return shift ? s.toUpperCase() : s; }

    private void letter(LinearLayout row, String c, int size) {
        key(row, up(c), 1, size, () -> {
            type(up(c));
            shift = false;
            open = null;
            draw();
        });
    }

    private void type(String text) {
        InputConnection in = getCurrentInputConnection();
        if (in != null) in.commitText(text, 1);
    }

    private void enter() {
        EditorInfo info = getCurrentInputEditorInfo();
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean multiline = (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        InputConnection in = getCurrentInputConnection();
        if (in != null && !multiline && action != EditorInfo.IME_ACTION_NONE
                && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            in.performEditorAction(action);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
    }

    private LinearLayout row(int height) {
        LinearLayout row = new LinearLayout(this);
        box.addView(row, new LinearLayout.LayoutParams(-1, height));
        return row;
    }

    private void key(LinearLayout row, String label, float weight, int size, Runnable action) {
        TextView k = new TextView(this);
        k.setText(label);
        k.setTextSize(size);
        k.setGravity(Gravity.CENTER);
        k.setTextColor(0xFFFFFFFF);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0xFF2B323C);
        normal.setCornerRadius(18);
        normal.setStroke(2, 0xFFFF7A00);
        k.setBackground(normal);
        k.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, weight);
        p.setMargins(4, 4, 4, 4);
        row.addView(k, p);
    }
}
