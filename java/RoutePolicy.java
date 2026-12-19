package app.stark.alfred;

import java.util.*;

/** Deterministic scoring. Capability and budget metadata are user-configured, not guessed. */
public final class RoutePolicy {
  public static final class Candidate {
    public final int id, quality, speed, cost;
    public final boolean vision, tools;
    public Candidate(int id, int quality, int speed, int cost, boolean vision, boolean tools) {
      this.id=id; this.quality=bound(quality); this.speed=bound(speed); this.cost=bound(cost);
      this.vision=vision; this.tools=tools;
    }
  }
  static int bound(int x){return Math.min(5,Math.max(1,x));}
  public static boolean complex(String text) {
    String s=text.toLowerCase(Locale.ROOT);
    return s.length()>700 || s.matches("(?s).*(analy[sz]|research|compare|workflow|plan|debug|reason|calculate|design|حلل|قارن|خطط|ابحث|صمم).*");
  }
  public static List<Candidate> rank(List<Candidate> input, String mode, String text, boolean image, boolean tool, int preferred, Map<Integer,Double> observed) {
    boolean hard=complex(text)||tool;
    List<Candidate> out=new ArrayList<>();
    for(Candidate c:input) if((!image||c.vision)&&(!tool||c.tools))out.add(c);
    out.sort((a,b)->Double.compare(score(b,mode,hard,preferred,observed),score(a,mode,hard,preferred,observed)));
    return out;
  }
  static double score(Candidate c,String mode,boolean hard,int preferred,Map<Integer,Double> observed){
    int q=hard?5:2,s=hard?2:4,k=3;
    if("quality".equals(mode)){q=7;s=1;k=1;}
    if("fast".equals(mode)){q=1;s=7;k=1;}
    if("economy".equals(mode)){q=2;s=2;k=7;}
    double latency=observed.getOrDefault(c.id,0.0);
    return q*c.quality+s*c.speed+k*(6-c.cost)+(c.id==preferred?0.3:0)-Math.min(3,latency/5000);
  }
}
