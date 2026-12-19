package app.stark.alfred;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Bounded SSE event framing; no platform dependency. */
final class EventStream {
  interface Consumer { boolean event(String data)throws Exception; }
  static boolean read(InputStream source,Consumer consumer)throws Exception{
    try(Reader r=new BufferedReader(new InputStreamReader(source,StandardCharsets.UTF_8))){
      StringBuilder line=new StringBuilder(),data=new StringBuilder();int c;
      while((c=r.read())!=-1){
        if(c=='\r')continue;
        if(c!='\n'){if(line.length()>=1048576)throw new IOException("SSE line limit");line.append((char)c);continue;}
        String s=line.toString();line.setLength(0);
        if(s.isEmpty()){
          if(data.length()>0){String value=data.toString();data.setLength(0);if(consumer.event(value))return true;}
        }else if(s.startsWith("data:")){
          if(data.length()>0)data.append('\n');
          String portion=s.substring(5);if(portion.startsWith(" "))portion=portion.substring(1);
          if(data.length()+portion.length()>1048576)throw new IOException("SSE event limit");
          data.append(portion);
        }
      }
      // A stream cut off before a complete event is not a successful completion.
      return false;
    }
  }
}
