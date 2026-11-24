package myau.event;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import myau.event.events.Event;
import myau.event.events.EventStoppable;
import org.apache.logging.log4j.LogManager;

/** Immutable dispatch snapshots; reflection runs only at registration. Exact event classes. */
public final class EventManager {
    private record Handler(Object owner, Method method, MethodHandle invoke, byte priority) {}

    private static volatile Map<Class<?>, List<Handler>> registry = Map.of();

    public static synchronized void register(Object owner) {
        Map<Class<?>, List<Handler>> next = new HashMap<>(registry);
        Method[] methods = owner.getClass().getDeclaredMethods();
        Arrays.sort(methods, Comparator.comparing(Method::toGenericString));
        for (Method method : methods) {
            EventTarget annotation = method.getAnnotation(EventTarget.class);
            if (annotation == null)
                continue;
            if (method.getParameterCount() != 1
                    || !Event.class.isAssignableFrom(method.getParameterTypes()[0])
                    || method.getReturnType() != void.class)
                throw new IllegalArgumentException("Invalid event handler: " + method);
            Class<?> type = method.getParameterTypes()[0];
            List<Handler> list = new ArrayList<>(next.getOrDefault(type, List.of()));
            if (list.stream().anyMatch(h -> h.owner == owner && h.method.equals(method)))
                continue;
            try {
                method.setAccessible(true);
                MethodHandle handle = MethodHandles.lookup().unreflect(method).bindTo(owner).asType(
                        MethodType.methodType(void.class, Event.class));
                list.add(new Handler(owner, method, handle, annotation.value()));
            } catch (IllegalAccessException e) {
                throw new IllegalArgumentException(method.toString(), e);
            }
            list.sort(Comparator.comparingInt(Handler::priority));
            next.put(type, List.copyOf(list));
        }
        registry = Map.copyOf(next);
    }

    public static synchronized void unregister(Object owner) {
        Map<Class<?>, List<Handler>> next = new HashMap<>();
        registry.forEach((type, list) -> {
            List<Handler> remaining = list.stream().filter(h -> h.owner != owner).toList();
            if (!remaining.isEmpty())
                next.put(type, remaining);
        });
        registry = Map.copyOf(next);
    }

    public static boolean hasListeners(Class<? extends Event> type) {
        return registry.containsKey(type);
    }

    public static <T extends Event> T call(T event) {
        for (Handler handler : registry.getOrDefault(event.getClass(), List.of())) {
            if (event instanceof EventStoppable stop && stop.isStopped())
                break;
            if (handler.owner instanceof myau.module.Module module
                    && (event instanceof myau.events.TickEvent || event instanceof myau.events.FrameEvent)
                    && myau.Myau.ready() && net.minecraft.client.Minecraft.getMinecraft().isGamePaused()
                    && !myau.Myau.gameplayAllowed(module)) {
                myau.Myau.releaseOwner(module);
                continue;
            }
            try {
                handler.invoke.invokeExact((Event) event);
            } catch (Throwable e) {
                if (e instanceof Error error)
                    throw error;
                LogManager.getLogger("Myaulex-Events").error("Event handler failed: " + handler.method, e);
            }
        }
        return event;
    }

    public static synchronized void clear() {
        registry = Map.of();
    }
}
