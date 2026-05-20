package com.yeyupiaoling.androidclient;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

/**
 * Main activity hosting all verification tabs via ViewPager2 + TabLayout.
 * Manages shared configuration and history state across fragments.
 */
public class MainActivity extends AppCompatActivity implements SettingsFragment.ConfigChangeListener {

    private static final String PREFS_NAME = "FunASR";

    private ViewPager2 viewPager;
    private TabLayout tabLayout;

    // Shared config values
    private String serverUrl;
    private String mode;
    private String chunkSize;
    private int chunkInterval;
    private String hotwords;
    private boolean itn;

    private static final String[] TAB_TITLES = {"实时语音", "文件转写", "历史记录", "设置"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Request permissions
        if (!hasPermissions()) {
            requestPermissions();
        }

        // Load saved config
        loadConfig();

        viewPager = findViewById(R.id.view_pager);
        tabLayout = findViewById(R.id.tab_layout);

        viewPager.setAdapter(new FragmentStateAdapter(this) {
            @NonNull
            @Override
            public Fragment createFragment(int position) {
                switch (position) {
                    case 0: return new RealtimeFragment();
                    case 1: return new FileTranscribeFragment();
                    case 2: return new HistoryFragment();
                    case 3: return new SettingsFragment();
                    default: return new Fragment();
                }
            }

            @Override
            public int getItemCount() {
                return TAB_TITLES.length;
            }
        });

        // Keep all tabs alive to preserve state
        viewPager.setOffscreenPageLimit(TAB_TITLES.length);

        new TabLayoutMediator(tabLayout, viewPager,
                (tab, position) -> tab.setText(TAB_TITLES[position])
        ).attach();

        // Apply config once fragments are ready
        viewPager.post(this::applyConfigToFragments);
    }

    private void loadConfig() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        serverUrl = prefs.getString("uri", SettingsFragment.DEFAULT_HOST);
        mode = prefs.getString("mode", "2pass");
        chunkSize = prefs.getString("chunk_size", "5,10,5");
        chunkInterval = prefs.getInt("chunk_interval", 10);
        hotwords = prefs.getString("hotwords", "阿里巴巴 20\n达摩院 20");
        itn = prefs.getBoolean("itn", true);
    }

    private void applyConfigToFragments() {
        for (int i = 0; i < TAB_TITLES.length; i++) {
            Fragment f = getSupportFragmentManager().findFragmentByTag("f" + i);
            if (f instanceof RealtimeFragment) {
                ((RealtimeFragment) f).updateConfig(serverUrl, mode, chunkSize, chunkInterval, hotwords, itn);
            } else if (f instanceof FileTranscribeFragment) {
                ((FileTranscribeFragment) f).updateConfig(serverUrl, mode, chunkSize, chunkInterval, hotwords, itn);
            }
        }
    }

    @Override
    public void onConfigChanged(String url, String mode, String chunkSize,
                                int chunkInterval, String hotwords, boolean itn) {
        this.serverUrl = url;
        this.mode = mode;
        this.chunkSize = chunkSize;
        this.chunkInterval = chunkInterval;
        this.hotwords = hotwords;
        this.itn = itn;
        applyConfigToFragments();
    }

    /**
     * Called by fragments to add a result to the shared history.
     */
    public void addToHistory(TranscriptionResult result) {
        Fragment f = getSupportFragmentManager().findFragmentByTag("f2");
        if (f instanceof HistoryFragment) {
            ((HistoryFragment) f).addResult(result);
        }
    }

    private boolean hasPermissions() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPermissions() {
        ActivityCompat.requestPermissions(this,
                new String[]{
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.READ_MEDIA_AUDIO,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                }, 1);
    }
}
