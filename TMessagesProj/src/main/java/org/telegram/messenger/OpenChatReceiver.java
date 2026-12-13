/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import org.telegram.ui.LaunchActivity;

public class OpenChatReceiver extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent == null) {
            finish();
            return;
        }
        if (intent.getAction() == null || !intent.getAction().startsWith("com.tmessages.openchat")) {
            finish();
            return;
        }
        Intent intent2 = new Intent(this, LaunchActivity.class);
        try {
            long chatId = intent.getLongExtra("chatId", intent.getIntExtra("chatId", 0));
            long userId = intent.getLongExtra("userId", intent.getIntExtra("userId", 0));
            int encId = intent.getIntExtra("encId", 0);
            if (chatId == 0 && userId == 0 && encId == 0) {
                finish();
                return;
            }
            intent2.setAction(intent.getAction());
            if (chatId != 0) {
                intent2.putExtra("chatId", chatId);
            }
            if (userId != 0) {
                intent2.putExtra("userId", userId);
            }
            if (encId != 0) {
                intent2.putExtra("encId", encId);
            }
            long topicId = intent.getLongExtra("topicId", 0);
            if (topicId != 0) {
                intent2.putExtra("topicId", topicId);
            }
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

        /*

         */
    }
}
