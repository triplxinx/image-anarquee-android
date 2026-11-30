package com.xxxink.bridge;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public final class ShareActivity extends Activity {
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        Intent received = getIntent();
        String action = received.getAction();
        if (Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            Intent share = new Intent(this, HostActivity.class)
                    .setAction(action).setType(received.getType())
                    .addFlags(received.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(received.getClipData());
            if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
                java.util.ArrayList<android.net.Uri> streams = received.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (streams != null) share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams);
            } else {
                android.net.Uri stream = received.getParcelableExtra(Intent.EXTRA_STREAM);
                if (stream != null) share.putExtra(Intent.EXTRA_STREAM, stream);
            }
            startActivity(share);
        }
        finish();
    }
}
