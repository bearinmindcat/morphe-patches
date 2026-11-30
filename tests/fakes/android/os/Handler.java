package android.os;
import java.util.*;
import java.util.concurrent.*;
public class Handler {
    private final Map<Runnable, List<ScheduledFuture<?>>> pending = new ConcurrentHashMap<>();
    public Handler(Looper l) {}
    public boolean post(Runnable r) { return postDelayed(r, 0); }
    public boolean postDelayed(Runnable r, long ms) {
        ScheduledFuture<?>[] f = new ScheduledFuture<?>[1];
        f[0] = Looper.EX.schedule(() -> { List<ScheduledFuture<?>> l = pending.get(r); if (l != null) l.remove(f[0]); try { r.run(); } catch (Throwable t) { t.printStackTrace(); } }, Math.max(0, ms), TimeUnit.MILLISECONDS);
        pending.computeIfAbsent(r, k -> new CopyOnWriteArrayList<>()).add(f[0]);
        return true;
    }
    public void removeCallbacks(Runnable r) { List<ScheduledFuture<?>> l = pending.remove(r); if (l != null) for (ScheduledFuture<?> f : l) f.cancel(false); }
}
