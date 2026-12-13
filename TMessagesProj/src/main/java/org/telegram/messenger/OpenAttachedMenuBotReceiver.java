package org.telegram.messenger;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import org.telegram.ui.LaunchActivity;

public class OpenAttachedMenuBotReceiver extends Activity {

    public static String ACTION = "com.tmessages.openshortcutbot";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent == null) {
            finish();
            return;
        }
        if (intent.getAction() == null || !intent.getAction().startsWith(ACTION)) {
            finish();
            return;
        }
        Intent intent2 = new Intent(this, LaunchActivity.class);
        try {
            long botId = intent.getLongExtra("botId", 0);
            if (botId == 0) {
                finish();
                return;
            }
            intent2.setAction(intent.getAction());
            intent2.putExtra("botId", botId);
            int account = intent.getIntExtra("currentAccount", -1);
            if (account >= 0 && account < UserConfig.MAX_ACCOUNT_COUNT) {
                intent2.putExtra("currentAccount", account);
            }
        } catch (Throwable e) {
            FileLog.e(e);
            finish();
            return;
        }
        try {
            startActivity(intent2);
        } catch (Throwable e) {
            FileLog.e(e);
        }
        finish();
    }
}
