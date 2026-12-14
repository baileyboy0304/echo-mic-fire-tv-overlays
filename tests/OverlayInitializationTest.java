import io.github.baileyboy0304.ksextras.OverlayInitialization;
public class OverlayInitializationTest {
  public static void main(String[] args){
    OverlayInitialization p=new OverlayInitialization(1000);
    assert !p.due(1000,true,"needs_initialization");
    assert !p.due(15999,true,"needs_initialization");
    assert p.due(16000,true,"needs_initialization");
    assert !p.due(19000,true,"needs_initialization");
    assert p.due(46000,true,"needs_initialization");
    assert p.due(47000,true,"ready");
    assert !p.due(50000,true,"ready");
    assert p.due(347000,true,"ready");
    assert !p.due(350000,false,"needs_initialization");
    assert p.due(353000,true,"needs_initialization");
    assert p.due(354000,true,"permission_required");
    assert !p.due(357000,true,"permission_required");
    OverlayInitialization normal=new OverlayInitialization(0);
    assert normal.due(100,true,"ready");
    assert !normal.due(200,true,"ready");
    System.out.println("Overlay initialization: grace, bounded retries, ready transition, opt-out and cold start passed");
  }
}
