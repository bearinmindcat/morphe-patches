package android.os;
import java.util.concurrent.*;
public final class Looper {
    static final Looper MAIN = new Looper();
    static volatile Thread mainThread;
    public static final ScheduledThreadPoolExecutor EX = new ScheduledThreadPoolExecutor(1, r -> { Thread t = new Thread(r, "main"); t.setDaemon(true); mainThread = t; return t; });
    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() { return Thread.currentThread() == mainThread ? MAIN : null; }
}
