package com.byd.signauto;

import android.Manifest;
import android.app.AlarmManager;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private Prefs prefs;
    private TextView tvEnv, tvEnvDetail, tvHistory, tvLog, tvMode;
    private Switch switchAuto, switchUseUri, switchScreenOff;
    private Button btnPickTime, btnSignNow, btnExtract, btnSaveUri;
    private EditText etUri;

    private static final int REQ_NOTIFICATION = 101;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = new Prefs(this);

        tvEnv = findViewById(R.id.tvEnv);
        tvEnvDetail = findViewById(R.id.tvEnvDetail);
        tvHistory = findViewById(R.id.tvHistory);
        tvLog = findViewById(R.id.tvLog);
        tvMode = findViewById(R.id.tvMode);
        switchAuto = findViewById(R.id.switchAuto);
        switchUseUri = findViewById(R.id.switchUseUri);
        switchScreenOff = findViewById(R.id.switchScreenOff);
        btnPickTime = findViewById(R.id.btnPickTime);
        btnSignNow = findViewById(R.id.btnSignNow);
        btnExtract = findViewById(R.id.btnExtract);
        btnSaveUri = findViewById(R.id.btnSaveUri);
        etUri = findViewById(R.id.etUri);

        requestNotificationPermission();

        // v1.0 遗留的 URI 是错的（抓成了车辆定位），升级时清掉一次
        clearLegacyBadUriOnce();
        prefs.migrateToV15();
        // 时间迁移后重排闹钟，确保升级用户立即使用 00:05
        if (prefs.isAutoEnabled()) {
            Scheduler.schedule(this);
        }

        etUri.setText(prefs.getUri());
        updateTimeLabel();
        switchAuto.setChecked(prefs.isAutoEnabled());
        switchUseUri.setChecked(prefs.isUseUri());
        switchScreenOff.setChecked(prefs.isScreenOffAfter());

        switchScreenOff.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setScreenOffAfter(isChecked);
            prefs.addLog(isChecked ? "已开启成功后自动熄屏" : "已关闭成功后自动熄屏");
        });

        switchUseUri.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setUseUri(isChecked);
            prefs.addLog(isChecked ? "已启用 URI 模式" : "已切回点击模式");
            refresh();
        });

        switchAuto.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.setAutoEnabled(isChecked);
            if (isChecked) {
                Scheduler.schedule(this);
                prefs.addLog("已开启每日自动签到");
            } else {
                Scheduler.cancel(this);
                prefs.addLog("已关闭每日自动签到");
            }
            refresh();
        });

        btnPickTime.setOnClickListener(v -> {
            TimePickerDialog dlg = new TimePickerDialog(this, (view, hour, minute) -> {
                prefs.setTime(hour, minute);
                updateTimeLabel();
                if (prefs.isAutoEnabled()) {
                    Scheduler.schedule(this);
                }
                refresh();
            }, prefs.getHour(), prefs.getMinute(), true);
            dlg.show();
        });

        btnSaveUri.setOnClickListener(v -> {
            String uri = etUri.getText().toString().trim();
            prefs.setUri(uri);
            Toast.makeText(this, uri.isEmpty() ? "已清空 URI" : "URI 已保存", Toast.LENGTH_SHORT).show();
            refresh();
        });

        btnExtract.setOnClickListener(v -> doExtract());

        btnSignNow.setOnClickListener(v -> {
            Intent svc = new Intent(this, SignService.class);
            svc.setAction(SignService.ACTION_SIGN);
            svc.putExtra(SignService.EXTRA_SOURCE, "manual");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
            Toast.makeText(this, "开始签到…", Toast.LENGTH_SHORT).show();
        });

        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    /**
     * v1.0 的快捷方式提取器会抓成「车辆位置」的 URI。
     * 升级到 v1.1 后把这类遗留 URI 清掉一次（只清一次，用 flag 记住）。
     */
    private void clearLegacyBadUriOnce() {
        if (prefs.isLegacyUriCleared()) return;
        String uri = prefs.getUri();
        if (uri != null && !uri.trim().isEmpty()) {
            prefs.setUri("");
            prefs.setUseUri(false);
            prefs.addLog("已清除 v1.0 遗留的错误 URI（抓成车辆定位的那个）");
        }
        prefs.setLegacyUriCleared(true);
    }

    private void updateTimeLabel() {
        btnPickTime.setText(String.format(Locale.CHINA, "%02d:%02d", prefs.getHour(), prefs.getMinute()));
    }

    private void refresh() {
        // 模式提示
        tvMode.setText(prefs.isUseUri()
                ? "当前模式：URI 拉起（需确认 URI 正确）"
                : "当前模式：点击模式（推荐，不依赖 URI）");
        tvMode.setTextColor(prefs.isUseUri() ? 0xFFD97706 : 0xFF1B6EF3);

        // 环境检测
        boolean root = RootShell.hasRoot();
        tvEnv.setText(root ? "Root：已授权 ✓" : "Root：未授权 ✗");
        tvEnvDetail.setText(root
                ? "点击模式：打开 App → 切到「我的」页 → 点右上角签到按钮"
                : "请在 Root 管理器（Magisk/KernelSU）中给本应用授予 root 权限");

        // 历史
        List<String> hist = prefs.getHistory();
        if (hist.isEmpty()) {
            tvHistory.setText("暂无记录");
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < hist.size(); i++) {
                String[] p = hist.get(i).split("\\|", 4);
                if (i > 0) sb.append("\n");
                if (p.length >= 4) {
                    sb.append(p[0]).append("  ").append(p[1]).append("  ").append(p[2]).append("\n    ").append(p[3]);
                } else {
                    sb.append(hist.get(i));
                }
            }
            tvHistory.setText(sb.toString());
        }

        // 日志
        tvLog.setText(prefs.getLog());

        // 下次时间
        if (prefs.isAutoEnabled()) {
            long next = Scheduler.nextTriggerMillis(this);
            String s = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(next));
            tvEnvDetail.append("\n下次签到：" + s);
        }
    }

    private void doExtract() {
        Toast.makeText(this, "正在提取…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            ShortcutExtractor.Result r = ShortcutExtractor.extract(this);
            runOnUiThread(() -> {
                if (r.found) {
                    // 只填入不自动保存，也不自动切模式——避免再次抓错导致误操作
                    etUri.setText(r.uri);
                    prefs.addLog("提取：" + r.message + " -> " + r.uri);
                    Toast.makeText(this,
                            "已提取到输入框。请确认后再点「保存 URI」并手动开启「使用 URI 拉起」",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, r.message, Toast.LENGTH_LONG).show();
                }
                refresh();
            });
        }, "byd-extract").start();
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION);
            }
        }
        // 精确闹钟权限（Android 12+）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null && !am.canScheduleExactAlarms()) {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            android.net.Uri.parse("package:" + getPackageName())));
                } catch (Exception ignored) {
                }
            }
        }
    }
}
