package org.bostwickenator.googlephotos;

import android.os.Bundle;
import android.os.AsyncTask;
import android.widget.TextView;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;

import com.github.ma1co.pmcademo.app.BaseActivity;

public class SettingsActivity extends BaseActivity {

    public static final String SETTING_UPLOAD_VIDEOS = "upload_videos";
    public static final String SETTING_UPLOAD_RAW = "upload_raw";
    public static final String SETTING_DELETE_AFTER_UPLOAD = "delete_after_upload";

    private SettingsStore mSharedPreferences;
    private AsyncTask<Void, Void, String> httpsCheck;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mSharedPreferences = SettingsStore.getSettingsStore();
        setContentView(R.layout.activity_settings);

        View buttonClearDatabase = findViewById(R.id.buttonClearUploadDatabase);

        buttonClearDatabase.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UploadRecordDatabase.getInstance().clearDatabase();
            }
        });

        setupCheckbox(R.id.checkBoxDeleteAfterUpload, SETTING_DELETE_AFTER_UPLOAD, false);
        setupCheckbox(R.id.checkBoxUploadVideos, SETTING_UPLOAD_VIDEOS, false);
        setupCheckbox(R.id.checkBoxUploadRaw, SETTING_UPLOAD_RAW, true);
        setupCheckbox(R.id.checkBoxTestChunked, "upload_fresh_connections", false);
        setupCheckbox(R.id.checkBoxTestLargeBuffer, "upload_large_blocks", false);
        final View buttonHttps = findViewById(R.id.buttonHttpsCheck);
        final TextView resultHttps = (TextView) findViewById(R.id.textHttpsCheck);
        buttonHttps.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (httpsCheck != null) return;
                buttonHttps.setEnabled(false);
                resultHttps.setText("Checking HTTPS...");
                httpsCheck = new AsyncTask<Void, Void, String>() {
                    @Override protected String doInBackground(Void... args) { return HttpsDiagnostics.run(); }
                    @Override protected void onPostExecute(String result) {
                        httpsCheck = null;
                        if (!isFinishing()) { resultHttps.setText(result); buttonHttps.setEnabled(true); }
                    }
                }.execute();
            }
        });
    }

    @Override protected void onDestroy() {
        if (httpsCheck != null) httpsCheck.cancel(true);
        super.onDestroy();
    }

    private void setupCheckbox(int id, final String setting, boolean def) {
        CheckBox checkBox = (CheckBox) findViewById(id);
        checkBox.setChecked(mSharedPreferences.getBoolean(setting, def));

        checkBox.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                mSharedPreferences.putBoolean(setting, isChecked);
            }
        });
    }
}
