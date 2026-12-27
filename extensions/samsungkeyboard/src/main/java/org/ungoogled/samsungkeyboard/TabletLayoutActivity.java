package org.ungoogled.samsungkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Issue #333's "Layout" row (settings_main_layout.xml) opens this through the Preference's own {@code <intent>} --
 * no click-listener code needed in the keyboard's own, obfuscated settings fragment. Translucent (manifest), so it
 * just shows the picker over whatever was behind it and closes.
 */
public final class TabletLayoutActivity extends Activity {
    private static final String[] MODES = {TabletLayout.AUTO, TabletLayout.TABLET, TabletLayout.PHONE};
    private static final String[] LABELS = {"Auto (by screen size)", "Tablet", "Phone"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String current = TabletLayout.mode();
        int checked = 0;
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(current)) checked = i;
        }
        final int[] choice = {checked};
        new AlertDialog.Builder(this)
                .setTitle("Layout")
                .setSingleChoiceItems(LABELS, checked, (dialog, which) -> choice[0] = which)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    TabletLayout.setMode(MODES[choice[0]]);
                    Toast.makeText(getApplicationContext(), "Restart the keyboard to apply it.", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(dialog -> finish())
                .show();
    }
}
