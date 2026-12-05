package studio.ellis.archivedesk;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Local handoff outcomes awaiting acknowledgement by the dashboard. */
public final class WorkOrderReceipts {
    private WorkOrderReceipts() {}

    private static SharedPreferences storage(Context context) {
        return context.getSharedPreferences("work-order-receipts",Context.MODE_PRIVATE);
    }

    public static void record(Context context,String job,String action,String result) {
        try {
            String key=UUID.randomUUID().toString();
            JSONObject entry=new JSONObject().put("key",key).put("job",job).put("action",action)
                .put("result",result).put("time",System.currentTimeMillis());
            storage(context).edit().putString(key,entry.toString()).commit();
        } catch(JSONException ignored) {}
    }

    public static String pending(Context context) {
        JSONArray result=new JSONArray();
        for(Object value:storage(context).getAll().values()) {
            if(!(value instanceof String))continue;
            try {result.put(new JSONObject((String)value));}catch(JSONException ignored){}
        }
        return result.toString();
    }

    public static void acknowledge(Context context,String key) {
        if(key!=null)storage(context).edit().remove(key).apply();
    }
}
