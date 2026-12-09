package com.remote.control;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int REQUEST_SCREEN_CAPTURE = 1001;

    private MediaProjectionManager projectionManager;
    private EditText etIpAddress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        etIpAddress = findViewById(R.id.etIpAddress);
        Button btnAccessibility = findViewById(R.id.btnAccessibility);
        Button btnStart = findViewById(R.id.btnStart);

        projectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);

        btnAccessibility.setOnClickListener(v -> {
            Intent settingsIntent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            startActivity(settingsIntent);
            Toast.makeText(this, "তালিকা থেকে 'PC Remote Control' অন করুন", Toast.LENGTH_LONG).show();
        });

        btnStart.setOnClickListener(v -> {
            String ip = etIpAddress.getText().toString().trim();
            if (ip.isEmpty()) {
                Toast.makeText(this, "আগে পিসির IP অ্যাড্রেস লিখুন", Toast.LENGTH_SHORT).show();
                return;
            }
            if (RemoteAccessibilityService.instance == null) {
                Toast.makeText(this, "আগে Accessibility পারমিশন অন করুন", Toast.LENGTH_LONG).show();
                return;
            }
            if (projectionManager != null) {
                startActivityForResult(projectionManager.createScreenCaptureIntent(), REQUEST_SCREEN_CAPTURE);
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SCREEN_CAPTURE && resultCode == Activity.RESULT_OK && data != null) {
            Intent serviceIntent = new Intent(this, ScreenCaptureService.class);
            serviceIntent.putExtra("PC_IP", etIpAddress.getText().toString().trim());
            serviceIntent.putExtra("RESULT_CODE", resultCode);
            serviceIntent.putExtra("DATA", data);

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
            Toast.makeText(this, "সার্ভারের সাথে কানেক্ট হচ্ছে...", Toast.LENGTH_SHORT).show();
        }
    }
}
