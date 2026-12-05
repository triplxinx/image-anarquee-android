package studio.ellis.archivedesk;

import android.util.Base64;
import java.io.*;
import java.net.URL;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Fixed-purpose transport for the local dashboard's timestamp client. */
final class TimestampTransport {
    private TimestampTransport() {}

    static String request(String service,String operation,String value) throws Exception {
        String address;
        boolean submit="submit".equals(operation);
        if("calendar-a".equals(service)||"calendar-b".equals(service)){
            if(value==null||!value.matches("[a-f0-9]{64}")||(!submit&&!"lookup".equals(operation)))
                throw new IOException("Invalid timestamp commitment");
            address="https://"+("calendar-a".equals(service)?"a":"b")+".pool.opentimestamps.org"+
                (submit?"/digest":"/timestamp/"+value);
        }else if("bitcoin".equals(service)){
            if("height".equals(operation)&&value!=null&&value.matches("[0-9]{1,9}"))
                address="https://blockstream.info/api/block-height/"+value;
            else if("block".equals(operation)&&value!=null&&value.matches("[a-f0-9]{64}"))
                address="https://blockstream.info/api/block/"+value;
            else throw new IOException("Invalid block lookup");
        }else throw new IOException("Unrecognized timestamp service");
        HttpURLConnection connection=(HttpURLConnection)new URL(address).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(6500);
        connection.setReadTimeout(10000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept","bitcoin".equals(service)?"application/json, text/plain":"application/vnd.opentimestamps.v1");
        try{
            if(submit){
                byte[] payload=new byte[32];
                for(int i=0;i<payload.length;i++)payload[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(payload.length);
                connection.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
                try(OutputStream output=connection.getOutputStream()){output.write(payload);}
            }
            int code=connection.getResponseCode();
            if(code!=200)throw new IOException("Timestamp service returned HTTP "+code);
            try(InputStream input=connection.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];
                for(int n;(n=input.read(buffer))!=-1;){
                    if(bytes.size()+n>65536)throw new IOException("Timestamp response exceeded its limit");
                    bytes.write(buffer,0,n);
                }
                return new JSONObject().put("bytes",Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP)).toString();
            }
        }finally{connection.disconnect();}
    }
}
