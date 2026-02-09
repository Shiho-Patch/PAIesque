package org.ojrandom.paiesque.data.healthconnect;

import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Simple activity to handle Health Connect permission rationale
 * Required for Health Connect permission flow (matches Gadgetbridge)
 */
public class HealthConnectPermissionsRationaleActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // This activity can be empty - it's just for the intent filter
        // Health Connect system will handle showing the rationale
        // Gadgetbridge has this same pattern
        finish();
    }
}