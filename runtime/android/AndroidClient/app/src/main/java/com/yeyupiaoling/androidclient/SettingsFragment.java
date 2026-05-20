package com.yeyupiaoling.androidclient;

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

/**
 * Settings fragment for configuring server connection, mode, chunk settings,
 * hotwords, ITN, and running connection tests.
 */
public class SettingsFragment extends Fragment {

    private static final String PREFS_NAME = "FunASR";
    private static final String KEY_URL = "uri";
    private static final String KEY_MODE = "mode";
    private static final String KEY_CHUNK_SIZE = "chunk_size";
    private static final String KEY_CHUNK_INTERVAL = "chunk_interval";
    private static final String KEY_HOTWORDS = "hotwords";
    private static final String KEY_ITN = "itn";

    public static final String DEFAULT_HOST = "ws://127.0.0.1:10095";

    private EditText serverUrl;
    private Button mode2pass, modeOffline, modeOnline;
    private Spinner chunkSizeSpinner;
    private EditText chunkInterval;
    private SwitchCompat itnSwitch;
    private EditText hotwordsInput;
    private TextView testResults;
    private Button btnTestConnection;

    private SharedPreferences prefs;

    // Callback interface for notifying parent activity of config changes
    public interface ConfigChangeListener {
        void onConfigChanged(String url, String mode, String chunkSize,
                             int chunkInterval, String hotwords, boolean itn);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        prefs = requireContext().getSharedPreferences(PREFS_NAME, 0);

        serverUrl = view.findViewById(R.id.server_url);
        mode2pass = view.findViewById(R.id.mode_2pass);
        modeOffline = view.findViewById(R.id.mode_offline);
        modeOnline = view.findViewById(R.id.mode_online);
        chunkSizeSpinner = view.findViewById(R.id.chunk_size_spinner);
        chunkInterval = view.findViewById(R.id.chunk_interval);
        itnSwitch = view.findViewById(R.id.itn_switch);
        hotwordsInput = view.findViewById(R.id.hotwords_input);
        testResults = view.findViewById(R.id.test_results);
        btnTestConnection = view.findViewById(R.id.btn_test_connection);
        Button btnDefault = view.findViewById(R.id.btn_default_server);

        // Load saved preferences
        loadPreferences();

        // Mode buttons
        mode2pass.setOnClickListener(v -> { setActiveMode("2pass"); saveConfig(); });
        modeOffline.setOnClickListener(v -> { setActiveMode("offline"); saveConfig(); });
        modeOnline.setOnClickListener(v -> { setActiveMode("online"); saveConfig(); });

        // Chunk size spinner
        String[] chunkPresets = {"5,10,5 (默认)", "8,8,4 (快速)", "0,10,5 (离线专用)", "3,10,5"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_dropdown_item, chunkPresets);
        chunkSizeSpinner.setAdapter(adapter);

        // Restore chunk size selection
        String savedChunkSize = prefs.getString(KEY_CHUNK_SIZE, "5,10,5");
        for (int i = 0; i < chunkPresets.length; i++) {
            if (chunkPresets[i].startsWith(savedChunkSize)) {
                chunkSizeSpinner.setSelection(i);
                break;
            }
        }

        // Save on change listeners
        chunkSizeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) {
                saveConfig();
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        View.OnFocusChangeListener saveListener = (v, hasFocus) -> { if (!hasFocus) saveConfig(); };
        chunkInterval.setOnFocusChangeListener(saveListener);

        itnSwitch.setOnCheckedChangeListener((button, checked) -> saveConfig());

        hotwordsInput.setOnFocusChangeListener(saveListener);

        btnDefault.setOnClickListener(v -> {
            serverUrl.setText(DEFAULT_HOST);
            saveConfig();
        });

        // Test connection button
        btnTestConnection.setOnClickListener(v -> testWebSocketConnection());
    }

    private void loadPreferences() {
        String url = prefs.getString(KEY_URL, "");
        serverUrl.setText(url.isEmpty() ? DEFAULT_HOST : url);

        String mode = prefs.getString(KEY_MODE, "2pass");
        setActiveMode(mode);

        String ci = String.valueOf(prefs.getInt(KEY_CHUNK_INTERVAL, 10));
        chunkInterval.setText(ci);

        itnSwitch.setChecked(prefs.getBoolean(KEY_ITN, true));

        String hw = prefs.getString(KEY_HOTWORDS, "阿里巴巴 20\n达摩院 20");
        if (hw != null && !hw.isEmpty()) {
            hotwordsInput.setText(hw);
        }
    }

    private void setActiveMode(String mode) {
        Button[] buttons = {mode2pass, modeOffline, modeOnline};
        String[] modes = {"2pass", "offline", "online"};
        int activeColor = 0xFF1E88E5;
        int inactiveColor = 0xFF9E9E9E;

        for (int i = 0; i < buttons.length; i++) {
            buttons[i].setBackgroundTintList(ColorStateList.valueOf(
                    modes[i].equals(mode) ? activeColor : inactiveColor));
        }
    }

    private String getActiveMode() {
        // Check which mode button has the active tint
        if (mode2pass.getBackgroundTintList() != null &&
                mode2pass.getBackgroundTintList().getDefaultColor() == 0xFF1E88E5) return "2pass";
        if (modeOffline.getBackgroundTintList() != null &&
                modeOffline.getBackgroundTintList().getDefaultColor() == 0xFF1E88E5) return "offline";
        return "online";
    }

    private String getChunkSize() {
        String selected = (String) chunkSizeSpinner.getSelectedItem();
        if (selected != null) {
            return selected.split(" ")[0]; // get "5,10,5" from "5,10,5 (默认)"
        }
        return "5,10,5";
    }

    private void saveConfig() {
        SharedPreferences.Editor editor = prefs.edit();
        editor.putString(KEY_URL, serverUrl.getText().toString().trim());
        editor.putString(KEY_MODE, getActiveMode());
        editor.putString(KEY_CHUNK_SIZE, getChunkSize());
        try {
            editor.putInt(KEY_CHUNK_INTERVAL,
                    Integer.parseInt(chunkInterval.getText().toString().trim()));
        } catch (NumberFormatException e) {
            editor.putInt(KEY_CHUNK_INTERVAL, 10);
        }
        editor.putBoolean(KEY_ITN, itnSwitch.isChecked());
        editor.putString(KEY_HOTWORDS, hotwordsInput.getText().toString().trim());
        editor.apply();

        // Notify parent
        if (getActivity() instanceof ConfigChangeListener) {
            ((ConfigChangeListener) getActivity()).onConfigChanged(
                    serverUrl.getText().toString().trim(),
                    getActiveMode(),
                    getChunkSize(),
                    Integer.parseInt(chunkInterval.getText().toString().trim()),
                    hotwordsInput.getText().toString().trim(),
                    itnSwitch.isChecked()
            );
        }
    }

    private void testWebSocketConnection() {
        saveConfig();
        testResults.setText("测试中...");

        final FunAsrWebSocket[] holder = new FunAsrWebSocket[1];
        holder[0] = new FunAsrWebSocket()
                .setServerUrl(serverUrl.getText().toString().trim())
                .setMode("offline")
                .setChunkSize("0,10,5")
                .setWavName("connection_test")
                .setCallback(new FunAsrWebSocket.Callback() {
                    @Override
                    public void onConnected() {
                        requireActivity().runOnUiThread(() ->
                                testResults.setText("[PASS] WebSocket 连接成功\n"
                                        + "服务器: " + serverUrl.getText().toString().trim()));
                        if (holder[0] != null) holder[0].disconnect();
                    }
                    @Override
                    public void onResult(TranscriptionResult result) {}
                    @Override
                    public void onComplete(TranscriptionResult finalResult) {}
                    @Override
                    public void onError(String message) {
                        requireActivity().runOnUiThread(() ->
                                testResults.setText("[FAIL] 连接失败: " + message));
                    }
                    @Override
                    public void onDisconnected(int code, String reason) {}
                });

        holder[0].connect();
    }
}
