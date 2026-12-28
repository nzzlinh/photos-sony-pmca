package org.bostwickenator.googlephotos;

import android.app.AlertDialog;
import android.content.DialogInterface;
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
                new AlertDialog.Builder(SettingsActivity.this).setTitle(R.string.clear_upload_database)
                        .setMessage(R.string.clear_upload_database_warning).setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.clear, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                UploadRecordDatabase.getInstance().clearDatabase();
                            }
                        }).show();
            }
        });

        setupDeleteCheckbox();
        setupCheckbox(R.id.checkBoxUploadVideos, SETTING_UPLOAD_VIDEOS, false);
        setupCheckbox(R.id.checkBoxUploadRaw, SETTING_UPLOAD_RAW, true);
        setupCheckbox(R.id.checkBoxFastUpload, GooglePhotosClient.SETTING_FAST_UPLOAD, true);
        setupCheckbox(R.id.checkBoxTestChunked, "upload_fresh_connections", false);
        setupCheckbox(R.id.checkBoxTestLargeBuffer, "upload_small_blocks", false);
        setupCheckbox(R.id.checkBoxRawStreaming, "upload_raw_streaming", false);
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

    /** Deleting originals is saved only after an explicit confirmation. */
    private void setupDeleteCheckbox() {
        final CheckBox checkBox = (CheckBox) findViewById(R.id.checkBoxDeleteAfterUpload);
        checkBox.setChecked(mSharedPreferences.getBoolean(SETTING_DELETE_AFTER_UPLOAD, false));
        checkBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (!checkBox.isChecked()) {
                    mSharedPreferences.putBoolean(SETTING_DELETE_AFTER_UPLOAD, false);
                    return;
                }
                checkBox.setChecked(false);
                new AlertDialog.Builder(SettingsActivity.this).setTitle(R.string.delete_files_after_upload)
                        .setMessage(R.string.delete_warning).setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.delete_confirm, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                mSharedPreferences.putBoolean(SETTING_DELETE_AFTER_UPLOAD, true);
                                checkBox.setChecked(true);
                            }
                        }).show();
            }
        });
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
