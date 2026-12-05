package com.ainative.erp.event;

import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 领域事件总线：发布即落事件存储（outbox），按订阅者幂等投递，失败重试后进死信队列。
 */
@Component
public class EventBus {
    private final RecordStore store;
    private final Map<String, List<Subscriber>> subscribers = new ConcurrentHashMap<String, List<Subscriber>>();
    private final java.util.concurrent.atomic.AtomicBoolean dispatching =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public static final class Subscriber {
        final String name;
        final Consumer<Map<String, Object>> handler;
        final int maxRetries;

        Subscriber(String name, Consumer<Map<String, Object>> handler, int maxRetries) {
            this.name = name;
            this.handler = handler;
            this.maxRetries = maxRetries;
        }
    }

    public EventBus(RecordStore store) {
        this.store = store;
    }

    public void subscribe(String eventType, String subscriberName, Consumer<Map<String, Object>> handler) {
        subscribers.computeIfAbsent(eventType, k -> new ArrayList<Subscriber>())
                .add(new Subscriber(subscriberName, handler, 3));
    }

    /** 发布事件并返回事件对象。事件先写入事件存储（模拟 transactional outbox）。 */
    public Map<String, Object> publish(String eventType, Map<String, Object> payload) {
        Map<String, Object> event = new LinkedHashMap<String, Object>();
        event.put("event_id", Ids.next("EVT"));
        event.put("event_type", eventType);
        event.put("payload", payload);
        event.put("occurred_at", Ids.nowIso());
        event.put("status", "pending");
        store.insert("events", event);
        return event;
    }

    /** 投递所有 pending 事件。返回本次统计。防止处理器内部再次 dispatch 导致递归。 */
    public Map<String, Object> dispatchAll() {
        if (!dispatching.compareAndSet(false, true)) {
            return Maps.of("delivered", 0, "failed", 0, "skipped", 0, "reentrant", true);
        }
        try {
            return doDispatch();
        } finally {
            dispatching.set(false);
        }
    }

    private Map<String, Object> doDispatch() {
        int delivered = 0, failed = 0, skipped = 0;
        int rounds = 0;
        // 多轮投递：处理器内部 publish 的新事件会在下一轮被处理，直到无 pending 事件。
        while (rounds < 20) {
            rounds++;
            int processedThisRound = 0;
            for (Map<String, Object> event : new ArrayList<Map<String, Object>>(store.rows("events"))) {
                if (!"pending".equals(event.get("status"))) continue;
                processedThisRound++;
                String type = String.valueOf(event.get("event_type"));
                List<Subscriber> subs = subscribers.get(type);
                if (subs == null || subs.isEmpty()) {
                    event.put("status", "delivered");
                    skipped++;
                    store.flush();
                    continue;
                }
                boolean allOk = true;
                for (Subscriber sub : subs) {
                    String key = String.valueOf(event.get("event_id")) + ":" + sub.name;
                    if (store.find("processed_events", "key", key) != null) continue;
                    boolean ok = invokeWithRetry(sub, event);
                    if (ok) {
                        store.insert("processed_events", Maps.of("key", key, "consumer", sub.name, "at", Ids.nowIso()));
                    } else {
                        allOk = false;
                        store.insert("dead_letters", Maps.of("event_id", event.get("event_id"), "consumer", sub.name,
                                "event_type", type, "reason", "重试" + sub.maxRetries + "次仍失败", "at", Ids.nowIso()));
                    }
                }
                event.put("status", allOk ? "delivered" : "failed");
                if (allOk) delivered++; else failed++;
                store.flush();
            }
            if (processedThisRound == 0) break; // 无 pending，结束
        }
        return Maps.of("delivered", delivered, "failed", failed, "skipped", skipped, "rounds", rounds);
    }

    private boolean invokeWithRetry(Subscriber sub, Map<String, Object> event) {
        for (int i = 0; i < sub.maxRetries; i++) {
            try {
                sub.handler.accept(event);
                return true;
            } catch (RuntimeException e) {
                if (i == sub.maxRetries - 1) return false;
            }
        }
        return false;
    }

    public List<Map<String, Object>> listEvents() {
        return new ArrayList<Map<String, Object>>(store.rows("events"));
    }

    public List<Map<String, Object>> listDeadLetters() {
        return new ArrayList<Map<String, Object>>(store.rows("dead_letters"));
    }
}
