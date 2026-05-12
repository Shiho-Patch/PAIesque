package org.ojrandom.paiesque.analysis;

import android.app.Dialog;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import org.ojrandom.paiesque.R;

import java.util.List;

public class MapSettingsDialogFragment extends DialogFragment {

    public interface MapSettingsListener {
        void onTileServerSelected(String serverName);
        void onAddCustomServer();
        void onEditCustomServer(TileServerConfig config);
        void onOfflineFolderSelected();
        void onOfflineModeChanged(boolean offline);
        void onCatalogDownload();
        void onClearCache();
        void onCacheLimitChanged(long maxBytes);
        List<TileServerConfig> getTileServers();
        String getSelectedTileServerName();
        Uri getOfflineFolderUri();
        boolean isOfflineModeActive();
        List<MapHelper.OfflineMapItem> getOfflineMapItems();
        long getCacheMaxBytes();
        long getCurrentCacheSizeBytes();
    }

    private MapSettingsListener listener;
    private String selectedTileServerName;

    private View onlineSection;
    private View offlineSection;

    public static MapSettingsDialogFragment newInstance() {
        return new MapSettingsDialogFragment();
    }

    @Override
    public void onAttach(@NonNull android.content.Context context) {
        super.onAttach(context);
        if (context instanceof MapSettingsListener) {
            listener = (MapSettingsListener) context;
        } else {
            throw new RuntimeException(context.toString() + " must implement MapSettingsListener");
        }
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        AlertDialog.Builder builder = new AlertDialog.Builder(requireActivity());
        ScrollView scroll = new ScrollView(requireActivity());
        LinearLayout root = new LinearLayout(requireActivity());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 16, 32, 16);

        root.addView(buildModeSwitch());
        onlineSection = buildOnlineServersSection();
        offlineSection = buildOfflineMapsSection();
        root.addView(onlineSection);
        root.addView(offlineSection);

        boolean offlineActive = listener.isOfflineModeActive();
        onlineSection.setVisibility(offlineActive ? View.GONE : View.VISIBLE);
        offlineSection.setVisibility(offlineActive ? View.VISIBLE : View.GONE);

        scroll.addView(root);
        builder.setView(scroll);
        builder.setPositiveButton("Close", null);
        return builder.create();
    }

    private View buildModeSwitch() {
        RadioGroup group = new RadioGroup(requireActivity());
        group.setOrientation(LinearLayout.HORIZONTAL);

        RadioButton rbOnline = new RadioButton(requireActivity());
        rbOnline.setText("Online");
        rbOnline.setId(View.generateViewId());
        RadioButton rbOffline = new RadioButton(requireActivity());
        rbOffline.setText("Offline");
        rbOffline.setId(View.generateViewId());

        boolean offlineActive = listener.isOfflineModeActive();
        rbOnline.setChecked(!offlineActive);
        rbOffline.setChecked(offlineActive);

        group.addView(rbOnline);
        group.addView(rbOffline);

        group.setOnCheckedChangeListener((g, checkedId) -> {
            boolean offline = checkedId == rbOffline.getId();
            onlineSection.setVisibility(offline ? View.GONE : View.VISIBLE);
            offlineSection.setVisibility(offline ? View.VISIBLE : View.GONE);
            listener.onOfflineModeChanged(offline);
        });

        return group;
    }

    private View buildOnlineServersSection() {
        LinearLayout section = new LinearLayout(requireActivity());
        section.setOrientation(LinearLayout.VERTICAL);

        TextView tvOnline = new TextView(requireActivity());
        tvOnline.setText("Online Servers");
        tvOnline.setTextSize(18);
        tvOnline.setTypeface(null, Typeface.BOLD);
        section.addView(tvOnline);

        selectedTileServerName = listener.getSelectedTileServerName();

        LinearLayout serverList = new LinearLayout(requireActivity());
        serverList.setOrientation(LinearLayout.VERTICAL);
        for (final TileServerConfig cfg : listener.getTileServers()) {
            LinearLayout row = new LinearLayout(requireActivity());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, 8, 0, 8);

            RadioButton rb = new RadioButton(requireActivity());
            rb.setText(cfg.name);
            rb.setChecked(cfg.name.equals(selectedTileServerName));
            rb.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) {
                    selectedTileServerName = cfg.name;
                    listener.onTileServerSelected(cfg.name);
                }
            });
            row.addView(rb, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (!cfg.isDefault) {
                Button editBtn = new Button(requireActivity());
                editBtn.setText("Edit");
                editBtn.setOnClickListener(v -> listener.onEditCustomServer(cfg));
                row.addView(editBtn);
            }
            serverList.addView(row);
        }
        section.addView(serverList);

        Button addBtn = new Button(requireActivity());
        addBtn.setText("Add custom server");
        addBtn.setOnClickListener(v -> listener.onAddCustomServer());
        section.addView(addBtn);

        TextView tvCacheInfo = new TextView(requireActivity());
        tvCacheInfo.setText("🔄 Tiles you view are automatically cached for offline use.");
        tvCacheInfo.setTextSize(13);
        tvCacheInfo.setPadding(0, 8, 0, 0);
        section.addView(tvCacheInfo);

        long currentSize = listener.getCurrentCacheSizeBytes();
        long maxBytes = listener.getCacheMaxBytes();
        TextView tvSize = new TextView(requireActivity());
        tvSize.setText(String.format("Current: %.1f MB / %d MB",
                currentSize / 1e6, maxBytes / (1024 * 1024)));
        section.addView(tvSize);

        EditText etLimit = new EditText(requireActivity());
        etLimit.setInputType(InputType.TYPE_CLASS_NUMBER);
        etLimit.setText(String.valueOf(maxBytes / (1024 * 1024)));
        etLimit.setId(R.id.et_cache_limit);
        section.addView(etLimit);

        etLimit.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                try {
                    long limit = Long.parseLong(etLimit.getText().toString()) * 1024 * 1024;
                    listener.onCacheLimitChanged(limit);
                } catch (NumberFormatException ignored) {}
            }
        });

        Button clearBtn = new Button(requireActivity());
        clearBtn.setText("Clear cache now");
        clearBtn.setOnClickListener(v -> listener.onClearCache());
        section.addView(clearBtn);

        return section;
    }

    private View buildOfflineMapsSection() {
        LinearLayout section = new LinearLayout(requireActivity());
        section.setOrientation(LinearLayout.VERTICAL);

        TextView tvOff = new TextView(requireActivity());
        tvOff.setText("Offline Maps");
        tvOff.setTextSize(18);
        tvOff.setTypeface(null, Typeface.BOLD);
        section.addView(tvOff);

        Button folderBtn = new Button(requireActivity());
        folderBtn.setText(listener.getOfflineFolderUri() == null ? "Select map folder" : "Change map folder");
        folderBtn.setOnClickListener(v -> listener.onOfflineFolderSelected());
        section.addView(folderBtn);

        List<MapHelper.OfflineMapItem> items = listener.getOfflineMapItems();

        if (items.isEmpty()) {
            TextView empty = new TextView(requireActivity());
            empty.setText("No offline maps found.\nPlace .map files in this folder or use the catalog.");
            section.addView(empty);
        } else {
            LinearLayout fileList = new LinearLayout(requireActivity());
            fileList.setOrientation(LinearLayout.VERTICAL);

            for (final MapHelper.OfflineMapItem item : items) {
                LinearLayout row = new LinearLayout(requireActivity());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, 8, 0, 8);

                RadioButton rb = new RadioButton(requireActivity());
                rb.setClickable(false);
                rb.setFocusable(false);
                // The selected flag is now correctly set in getAvailableOfflineMaps
                rb.setChecked(item.selected);

                TextView ftv = new TextView(requireActivity());
                ftv.setText(item.displayName);
                ftv.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                row.addView(rb);
                row.addView(ftv);

                row.setOnClickListener(v -> {
                    if (listener instanceof AnalysisActivity) {
                        AnalysisActivity act = (AnalysisActivity) listener;
                        act.selectOfflineMap(item);
                        act.onOfflineModeChanged(true);
                    }
                    updateOfflineRadioButtons(fileList, rb);
                });

                fileList.addView(row);
            }
            section.addView(fileList);
        }

        Button catalogBtn = new Button(requireActivity());
        catalogBtn.setText("Download from catalog");
        catalogBtn.setOnClickListener(v -> listener.onCatalogDownload());
        section.addView(catalogBtn);

        return section;
    }

    private void updateOfflineRadioButtons(LinearLayout fileList, RadioButton checkedRb) {
        for (int i = 0; i < fileList.getChildCount(); i++) {
            View child = fileList.getChildAt(i);
            if (child instanceof LinearLayout) {
                View radio = ((LinearLayout) child).getChildAt(0);
                if (radio instanceof RadioButton) {
                    ((RadioButton) radio).setChecked(radio == checkedRb);
                }
            }
        }
    }
}