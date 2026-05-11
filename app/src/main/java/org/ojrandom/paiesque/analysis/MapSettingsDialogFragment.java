package org.ojrandom.paiesque.analysis;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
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
        void onPrepareOfflineMaps();
        void onRemoveOfflineFile(ITileSource source);
        void onCatalogDownload();
        void onClearCache();
        void onCacheLimitChanged(long maxBytes);
        List<TileServerConfig> getTileServers();
        String getSelectedTileServerName();
        Uri getOfflineFolderUri();
        boolean isOfflineModeActive();
        boolean isOfflineScanComplete();
        List<ITileSource> getOfflineTileSources();
        String getOfflineSourceDisplayName(ITileSource src);
        long getCacheMaxBytes();
        long getCurrentCacheSizeBytes();
    }

    private MapSettingsListener listener;
    private String selectedTileServerName;

    public static MapSettingsDialogFragment newInstance() {
        return new MapSettingsDialogFragment();
    }

    @Override
    public void onAttach(@NonNull android.content.Context context) {
        super.onAttach(context);
        if (context instanceof MapSettingsListener) {
            listener = (MapSettingsListener) context;
        } else {
            throw new RuntimeException(context.toString()
                    + " must implement MapSettingsListener");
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

        root.addView(buildOnlineServersSection());
        root.addView(buildOfflineModeSection());
        TextView tvCacheInfo = new TextView(requireActivity());
        tvCacheInfo.setText("🔄 Tiles you view are automatically cached for offline use.");
        tvCacheInfo.setTextSize(13);
        tvCacheInfo.setPadding(0, 8, 0, 0);
        root.addView(tvCacheInfo);
        root.addView(buildOfflineMapsSection());
        root.addView(buildTileCacheSection());

        scroll.addView(root);
        builder.setView(scroll);
        builder.setPositiveButton("Save", (d, w) -> {
            EditText etLimit = root.findViewById(R.id.et_cache_limit);
            if (etLimit != null) {
                try {
                    long limit = Long.parseLong(
                            etLimit.getText().toString()) * 1024 * 1024;
                    listener.onCacheLimitChanged(limit);
                } catch (NumberFormatException ignored) {}
            }
        });
        builder.setNegativeButton("Cancel", null);
        return builder.create();
    }

    // ---------------------------------------------------------------
    // Sections
    // ---------------------------------------------------------------

    private View buildOnlineServersSection() {
        LinearLayout section = new LinearLayout(requireActivity());
        section.setOrientation(LinearLayout.VERTICAL);

        TextView tvOnline = new TextView(requireActivity());
        tvOnline.setText("Online Servers");
        tvOnline.setTextSize(18);
        tvOnline.setTypeface(null, Typeface.BOLD);
        section.addView(tvOnline);

        // Always take the current selection from the activity
        selectedTileServerName = listener.getSelectedTileServerName();

        LinearLayout serverList = new LinearLayout(requireActivity());
        serverList.setOrientation(LinearLayout.VERTICAL);
        for (final TileServerConfig cfg : listener.getTileServers()) {
            LinearLayout row = new LinearLayout(requireActivity());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, 8, 0, 8);

            RadioButton rb = new RadioButton(requireActivity());
            rb.setText(cfg.name);
            // Only check the one that actually matches the current selection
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
                editBtn.setOnClickListener(v ->
                        listener.onEditCustomServer(cfg));
                row.addView(editBtn);
            }
            serverList.addView(row);
        }
        section.addView(serverList);

        Button addBtn = new Button(requireActivity());
        addBtn.setText("Add custom server");
        addBtn.setOnClickListener(v -> listener.onAddCustomServer());
        section.addView(addBtn);

        return section;
    }

    private View buildOfflineModeSection() {
        CheckBox cbOffline = new CheckBox(requireActivity());
        boolean scanComplete = listener.isOfflineScanComplete();
        boolean offlineActive = listener.isOfflineModeActive();
        int numMaps = listener.getOfflineTileSources().size();

        cbOffline.setEnabled(true);
        if (scanComplete && numMaps > 0) {
            cbOffline.setText("Work offline (" + numMaps + " maps available)");
        } else if (scanComplete) {
            cbOffline.setText("Work offline (no maps found)");
        } else {
            cbOffline.setText("Work offline (scanning…)");
        }
        cbOffline.setChecked(offlineActive);
        cbOffline.setOnCheckedChangeListener((btn, checked) ->
                listener.onOfflineModeChanged(checked));
        return cbOffline;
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
        folderBtn.setText(listener.getOfflineFolderUri() == null
                ? "Select map folder" : "Change map folder");
        folderBtn.setOnClickListener(v -> listener.onOfflineFolderSelected());
        section.addView(folderBtn);

        Uri offlineFolderUri = listener.getOfflineFolderUri();
        if (offlineFolderUri != null) {
            TextView pathTv = new TextView(requireActivity());
            pathTv.setText("Folder: " + offlineFolderUri.toString());
            section.addView(pathTv);

            LinearLayout fileList = new LinearLayout(requireActivity());
            fileList.setOrientation(LinearLayout.VERTICAL);

            List<ITileSource> sources = listener.getOfflineTileSources();
            if (sources.isEmpty()) {
                TextView empty = new TextView(requireActivity());
                empty.setText("No offline map files found.\n"
                        + "Copy .mbtiles files to this folder, "
                        + "or use the catalog below.");
                fileList.addView(empty);
            } else {
                for (final ITileSource src : sources) {
                    LinearLayout row = new LinearLayout(requireActivity());
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);

                    TextView ftv = new TextView(requireActivity());
                    String info = listener.getOfflineSourceDisplayName(src);
                    int minZoom = src.getMinimumZoomLevel();
                    int maxZoom = src.getMaximumZoomLevel();
                    if (minZoom != maxZoom)
                        info += "  (zoom " + minZoom + "–" + maxZoom + ")";
                    ftv.setText(info);
                    ftv.setLayoutParams(new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.addView(ftv);

                    Button removeBtn = new Button(requireActivity());
                    removeBtn.setText("✕");
                    removeBtn.setMinWidth(0);
                    removeBtn.setMinHeight(0);
                    removeBtn.setPadding(24, 8, 24, 8);
                    removeBtn.setOnClickListener(v -> {
                        new AlertDialog.Builder(requireActivity())
                                .setTitle("Remove offline map")
                                .setMessage("Delete "
                                        + listener.getOfflineSourceDisplayName(src)
                                        + " from the offline folder and cache?")
                                .setPositiveButton("Remove", (d, w) ->
                                        listener.onRemoveOfflineFile(src))
                                .setNegativeButton("Cancel", null)
                                .show();
                    });
                    row.addView(removeBtn);
                    fileList.addView(row);
                }
            }
            section.addView(fileList);
        }

        Button catalogBtn = new Button(requireActivity());
        catalogBtn.setText("Download from catalog");
        catalogBtn.setOnClickListener(v -> listener.onCatalogDownload());
        section.addView(catalogBtn);

        return section;
    }

    private View buildTileCacheSection() {
        LinearLayout section = new LinearLayout(requireActivity());
        section.setOrientation(LinearLayout.VERTICAL);

        TextView tvCache = new TextView(requireActivity());
        tvCache.setText("Tile Cache");
        tvCache.setTextSize(18);
        tvCache.setTypeface(null, Typeface.BOLD);
        section.addView(tvCache);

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

        Button clearBtn = new Button(requireActivity());
        clearBtn.setText("Clear cache now");
        clearBtn.setOnClickListener(v -> listener.onClearCache());
        section.addView(clearBtn);

        return section;
    }
}