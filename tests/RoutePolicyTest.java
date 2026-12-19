package app.stark.alfred;
import java.util.*;
public class RoutePolicyTest {
  static void check(boolean b){if(!b)throw new AssertionError();}
  public static void main(String[] a){
    List<RoutePolicy.Candidate> candidates=Arrays.asList(
      new RoutePolicy.Candidate(0,5,1,5,true,true),
      new RoutePolicy.Candidate(1,2,5,1,false,true),
      new RoutePolicy.Candidate(2,3,3,3,true,false));
    Map<Integer,Double> latency=new HashMap<>();
    check(RoutePolicy.rank(candidates,"quality","research",false,false,1,latency).get(0).id==0);
    check(RoutePolicy.rank(candidates,"economy","hello",false,false,0,latency).get(0).id==1);
    check(RoutePolicy.rank(candidates,"fast","hello",false,false,0,latency).get(0).id==1);
    check(RoutePolicy.rank(candidates,"balanced","hello",true,true,0,latency).size()==1);
    check(RoutePolicy.rank(candidates,"balanced","hello",true,true,0,latency).get(0).id==0);
    check(RoutePolicy.rank(Collections.emptyList(),"fast","hi",false,false,0,latency).isEmpty());
    check(RoutePolicy.complex("Design a workflow"));check(!RoutePolicy.complex("Hello"));
    System.out.println("7 routing assertions passed");
  }
}
