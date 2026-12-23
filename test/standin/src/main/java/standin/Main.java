package standin;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

import java.io.InputStream;

public class Main extends Activity {
    @Override protected void onCreate(Bundle b) { super.onCreate(b); show(getIntent()); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); show(i); }

    private void show(Intent i) {
        StringBuilder s = new StringBuilder(getPackageName() + " action=" + i.getAction() + " data=" + i.getData() + " display=" + getDisplay().getDisplayId());
        Uri u = i.getData();
        if (i.getExtras() != null) for (String k : i.getExtras().keySet()) {
            Object v = i.getExtras().get(k);
            s.append(' ').append(k).append('=').append(v);
            if (u == null && String.valueOf(v).startsWith("content:")) u = Uri.parse(String.valueOf(v));
        }
        try (InputStream in = u == null ? null : getContentResolver().openInputStream(u)) {
            byte[] x = new byte[64];
            int n = in == null ? -1 : in.read(x);
            s.append(" READ=").append(n < 0 ? "nothing" : new String(x, 0, n).trim());
        } catch (Exception e) { s.append(" READ failed: ").append(e); }
        Log.i("STANDIN", s.toString());
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(0xffffffff);
        setContentView(t);
    }
}
