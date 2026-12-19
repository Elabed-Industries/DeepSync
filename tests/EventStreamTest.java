package app.stark.alfred;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class EventStreamTest{
 static InputStream in(String s){return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));}
 public static void main(String[] a)throws Exception{
  List<String> events=new ArrayList<>();
  boolean end=EventStream.read(in(": ping\r\ndata: hello\r\ndata: world\r\n\r\ndata: [DONE]\n\n"),v->{events.add(v);return "[DONE]".equals(v);});
  if(!end||!events.equals(Arrays.asList("hello\nworld","[DONE]")))throw new AssertionError(events);
  if(EventStream.read(in("data: unfinished"),v->true))throw new AssertionError("Truncated event accepted");
  if(EventStream.read(in("data: chunk\n\n"),v->false))throw new AssertionError("Missing terminator accepted");
  System.out.println("3 SSE framing assertions passed");
 }
}
