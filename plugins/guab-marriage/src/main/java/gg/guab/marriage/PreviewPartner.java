package gg.guab.marriage;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The stand-in partner for the ceremony preview path. The ceremony only
 * knows how to talk to a {@link Player}, so the mannequin is wrapped in a thin
 * proxy: calls the scene actually makes (location, teleport, pose, titles) are
 * answered by the mannequin, while player-only things like chat and titles are
 * ignored. Nothing here is ever stored as a marriage.
 */
final class PreviewPartner implements InvocationHandler {

    private final Mannequin mannequin;
    private final String name;
    private final Player player;

    private PreviewPartner(Mannequin mannequin, String name) {
        this.mannequin = mannequin;
        this.name = name;
        this.player = (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                this);
    }

    static PreviewPartner create(NamespacedKey sceneKey, Location location, String name) {
        if (location == null || location.getWorld() == null) {
            throw new IllegalArgumentException("preview location has no world");
        }
        Mannequin mannequin = location.getWorld().spawn(location, Mannequin.class);
        mannequin.setProfile(Mannequin.defaultProfile());
        mannequin.customName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
        mannequin.setCustomNameVisible(true);
        mannequin.setDescription(Component.text("Wedding preview", NamedTextColor.GRAY));
        mannequin.setImmovable(true);
        mannequin.setGravity(false);
        mannequin.setSilent(true);
        mannequin.setInvulnerable(true);
        mannequin.setCollidable(false);
        mannequin.setPersistent(false);
        mannequin.setRemoveWhenFarAway(true);
        mannequin.getPersistentDataContainer().set(sceneKey, PersistentDataType.BYTE, (byte) 1);
        return new PreviewPartner(mannequin, name);
    }

    Player player() {
        return player;
    }

    void remove() {
        if (!mannequin.isValid()) {
            return;
        }
        mannequin.getWorld().spawnParticle(Particle.CLOUD,
                mannequin.getLocation().add(0, 1, 0), 8, 0.3, 0.4, 0.3, 0.02);
        mannequin.remove();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String methodName = method.getName();
        switch (methodName) {
            case "equals" -> {
                return proxy == args[0];
            }
            case "hashCode" -> {
                return System.identityHashCode(proxy);
            }
            case "toString" -> {
                return "PreviewPartner[" + name + "]";
            }
            case "getName", "getDisplayName", "getPlayerListName" -> {
                return name;
            }
            case "name" -> {
                return Component.text(name);
            }
            case "isOnline" -> {
                return mannequin.isValid();
            }
            case "getGameMode" -> {
                return GameMode.SURVIVAL;
            }
            case "unsetFixedPose" -> {
                return null;
            }
            case "getWalkSpeed" -> {
                return 0.2f;
            }
            case "setWalkSpeed", "setFlySpeed" -> {
                return null;
            }
            case "getFlySpeed" -> {
                return 0.1f;
            }
            case "getPlayerTime", "getPlayerTimeOffset" -> {
                return 0L;
            }
            case "isPlayerTimeRelative" -> {
                return true;
            }
            case "getPlayerWeather" -> {
                return null;
            }
            case "setPlayerTime", "setPlayerWeather", "resetPlayerWeather", "resetPlayerTime" -> {
                return null;
            }
            case "sendMessage", "sendRichMessage", "sendPlainMessage", "showTitle", "playSound",
                 "stopSound", "showDialog", "closeDialog", "openBook", "sendActionBar",
                 "sendPlayerListHeader", "sendPlayerListFooter", "sendPlayerListHeaderAndFooter",
                 "showBossBar", "hideBossBar", "resetTitle", "clearTitle",
                 "sendResourcePacks", "removeResourcePacks", "clearResourcePacks" -> {
                return null;
            }
            case "getInventory", "getEnderChest", "getOpenInventory", "getScoreboard",
                 "getWorldBorder", "getAddress", "getBedSpawnLocation", "getCompassTarget" -> {
                return null;
            }
            case "isOp", "hasPermission", "isPermissionSet" -> {
                return false;
            }
            case "getEffectivePermissions" -> {
                return Set.of();
            }
            case "recalculatePermissions" -> {
                return null;
            }
            case "getProtocolVersion" -> {
                return 0;
            }
            case "getClientBrandName" -> {
                return "mannequin";
            }
            default -> {
                // Delegate to the mannequin when it has the same method.
            }
        }

        try {
            Method delegate = mannequin.getClass().getMethod(methodName, method.getParameterTypes());
            Object result = delegate.invoke(mannequin, args);
            Class<?> returnType = method.getReturnType();
            if (returnType == void.class || returnType.isPrimitive()
                    || result == null || returnType.isInstance(result)) {
                return result;
            }
            return defaultValue(returnType);
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException ignored) {
            return defaultValue(method.getReturnType());
        }
    }

    private Object defaultValue(Class<?> type) {
        if (type == void.class) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0.0f;
        }
        if (type == double.class) {
            return 0.0d;
        }
        if (type == String.class) {
            return name;
        }
        if (type == Component.class) {
            return Component.empty();
        }
        if (type == Location.class) {
            return mannequin.getLocation();
        }
        if (type == World.class) {
            return mannequin.getWorld();
        }
        if (type == UUID.class) {
            return mannequin.getUniqueId();
        }
        if (type == GameMode.class) {
            return GameMode.SURVIVAL;
        }
        if (type == WeatherType.class) {
            return null;
        }
        if (type == Collection.class || type == List.class) {
            return List.of();
        }
        if (type == Set.class) {
            return Set.of();
        }
        if (type == Map.class) {
            return Map.of();
        }
        return null;
    }
}
