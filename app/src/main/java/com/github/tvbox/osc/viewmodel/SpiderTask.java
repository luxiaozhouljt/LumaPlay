package com.github.tvbox.osc.viewmodel;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** 扩展调用有独立时限。即使插件忽略中断，也不能无限占用线程或阻塞其他页面。 */
final class SpiderTask {
    private static final ThreadPoolExecutor workers = new ThreadPoolExecutor(
            0, 6, 30, TimeUnit.SECONDS, new SynchronousQueue<>());
    private static final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1);

    static {
        timer.setRemoveOnCancelPolicy(true);
    }

    private SpiderTask() {}

    static <T> void run(Callable<T> call, Consumer<T> result) {
        FutureTask<T> task = new FutureTask<T>(call) {
            private final ScheduledFuture<?> timeout = timer.schedule(() -> cancel(true), 15, TimeUnit.SECONDS);

            @Override protected void done() {
                timeout.cancel(false);
                T value = null;
                if (!isCancelled()) {
                    try {
                        value = get();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (java.util.concurrent.ExecutionException e) {
                        e.printStackTrace();
                    }
                }
                result.accept(value);
            }
        };
        try {
            workers.execute(task);
        } catch (RejectedExecutionException full) {
            task.cancel(false);
        }
    }
}
