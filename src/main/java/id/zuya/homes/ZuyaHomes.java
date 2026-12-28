package id.zuya.homes;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;

public final class ZuyaHomes extends JavaPlugin {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final Set<UUID> teleporting = new HashSet<>();
    private final Map<UUID, Location> previous = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private File file;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        file = new File(getDataFolder(), "homes.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Hanya untuk pemain.");
            return true;
        }
        String arg = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : null;
        switch (cmd.getName()) {
            case "sethome" -> setHome(p, args);
            case "delhome" -> {
                String found = arg == null ? null : resolve(p, arg);
                if (found != null) openDelete(p, found);
                else msg(p, "<red>Pakai: /delhome <nama atau nomor slot>");
            }
            case "back" -> {
                Location last = previous.get(p.getUniqueId());
                if (last == null) msg(p, "<red>Belum ada lokasi sebelumnya.");
                else travel(p, last, "lokasi sebelumnya");
            }
            default -> {
                if (arg == null) openMenu(p);
                else {
                    String found = resolve(p, arg);
                    if (found != null) teleport(p, found);
                    else msg(p, "<red>Home tidak ditemukan.");
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p) || args.length != 1 || cmd.getName().equals("back")) return List.of();
        String typed = args[0].toLowerCase(Locale.ROOT);
        return homes(p).stream().filter(n -> n.startsWith(typed)).toList();
    }

    private void openMenu(Player p) {
        Map<Integer, String> slots = slots(p);
        List<ActionButton> buttons = new ArrayList<>();
        for (int i = 1; i <= limit(); i++) {
            int slot = i;
            String name = slots.get(slot);
            if (name == null) {
                buttons.add(button("<white>New Home", "Slot " + slot + ": simpan lokasi sekarang", 70, (v, a) -> {
                    create(p, unique(p, "home" + slot), slot);
                    openMenu(p);
                }));
            } else {
                String shown = name.equals("home" + slot) ? "Home " + slot
                    : Character.toUpperCase(name.charAt(0)) + name.substring(1);
                String mark = favorites(p).contains(name) ? "<gold>★" : data.contains(iconPath(p, name)) ? sprite(p, name) + " " : "";
                buttons.add(button(mark + "<white>" + shown, "Slot " + slot + ": " + name, 70, (v, a) -> openHome(p, name)));
            }
        }
        DialogBase base = DialogBase.builder(mm("<white>MANAJEMEN HOME (MAX " + limit() + ")"))
            .body(List.of(DialogBody.plainMessage(
                mm("<gray>Klik slot untuk menyimpan lokasi atau teleport."))))
            .build();
        show(p, base, DialogType.multiAction(buttons).columns(5)
            .exitAction(ActionButton.builder(mm("Close")).width(200).build()).build());
    }

    private void openHome(Player p, String name) {
        Location l = location(p, name);
        if (l == null) { openMenu(p); return; }
        boolean fav = favorites(p).contains(name);
        String dimension = l.getWorld().getEnvironment() == World.Environment.NETHER ? "<red>Nether"
            : l.getWorld().getEnvironment() == World.Environment.THE_END ? "<light_purple>The End"
            : "<green>Overworld";
        show(p, base("<gradient:#00e5ff:#b388ff><bold>" + name, "<gray>Dimensi: " + dimension, icon(p, name)).build(),
            DialogType.multiAction(List.of(
                button("<green>➤ Teleport", "Pergi ke sini", (v, a) -> teleport(p, name)),
                button(fav ? "<gray>☆ Lepas favorit" : "<gold>★ Favorit", "Tandai dengan bintang", (v, a) -> {
                    setFavorite(p, name, !fav);
                    openHome(p, name);
                }),
                button("<aqua>⟳ Pindahkan", "Ganti ke lokasi kamu sekarang", (v, a) -> openMove(p, name)),
                button("<yellow>✎ Ganti nama", "Ubah nama home", (v, a) -> openRename(p, name)),
                button("<light_purple>❖ Ikon", "Ganti ikon home", (v, a) -> openIcon(p, name)),
                button("<red>✖ Hapus", "Hapus home", (v, a) -> openDelete(p, name))
            )).columns(2).exitAction(button("<gray>← Menu", "Ke menu", (v, a) -> openMenu(p))).build());
    }

    private void openIcon(Player p, String name) {
        DialogBase base = base("<light_purple><bold>Ikon " + name,
                "<gray>Ketik nama item/block (contoh: diamond, tnt)\n<gray>atau pegang itemnya di tangan.", icon(p, name))
            .inputs(List.of(DialogInput.text("item", mm("Nama item")).maxLength(64).build()))
            .build();
        show(p, base, DialogType.multiAction(List.of(
                button("<green>✔ Pakai nama", "Gunakan nama yang diketik", (v, a) -> {
                    String typed = v.getText("item");
                    setIcon(p, name, typed == null || typed.isBlank() ? null
                        : Material.matchMaterial(typed.trim().replace(' ', '_')));
                }),
                button("<aqua>✋ Item di tangan", "Gunakan item yang dipegang",
                    (v, a) -> setIcon(p, name, p.getInventory().getItemInMainHand().getType()))
            )).columns(2).exitAction(button("<gray>← Kembali", "Ke home", (v, a) -> openHome(p, name))).build());
    }

    private void setIcon(Player p, String name, Material m) {
        if (m == null || m.isAir() || !m.isItem()) {
            msg(p, "<red>Item tidak ditemukan.");
        } else if (homes(p).contains(name)) {
            data.set(iconPath(p, name), m.name());
            save();
            msg(p, "<green>Ikon " + name + " diganti.");
        }
        openHome(p, name);
    }

    private static String iconPath(Player p, String name) {
        return "icons." + p.getUniqueId() + "." + name;
    }

    private Material icon(Player p, String name) {
        Material m = Material.matchMaterial(data.getString(iconPath(p, name), "RED_BED"));
        return m != null && m.isItem() ? m : Material.RED_BED;
    }

    private int limit() {
        return getConfig().getInt("home-limit", 100);
    }

    private String sprite(Player p, String name) {
        if (!data.contains(iconPath(p, name))) return "<aqua>⌂";
        Material m = icon(p, name);
        String key = m.getKey().getKey();
        String block = switch (m) {
            case GRASS_BLOCK -> "grass_block_side";
            case TNT -> "tnt_side";
            case CRAFTING_TABLE -> "crafting_table_front";
            case FURNACE -> "furnace_front";
            case COMMAND_BLOCK -> "command_block_front";
            case CHAIN_COMMAND_BLOCK -> "chain_command_block_front";
            case REPEATING_COMMAND_BLOCK -> "repeating_command_block_front";
            case BARREL, PUMPKIN, MELON -> key + "_side";
            case STONE, DIRT, COBBLESTONE, SAND, GRAVEL, BEDROCK, OBSIDIAN, GLASS, BRICKS,
                 GLOWSTONE, NETHERRACK, END_STONE, DEEPSLATE, BOOKSHELF, SPONGE, DIAMOND_BLOCK,
                 GOLD_BLOCK, IRON_BLOCK, EMERALD_BLOCK, NETHERITE_BLOCK, LAPIS_BLOCK,
                 REDSTONE_BLOCK, COAL_BLOCK -> key;
            default -> key.matches(".*(_wool|_planks|_concrete|_concrete_powder|_terracotta|_ore|_log|_leaves|_glass)") ? key : null;
        };
        if (m.isBlock()) {
            return block == null ? "<aqua>⌂" : "<white><sprite:\"minecraft:blocks\":\"block/" + block + "\"></white>";
        }
        String item = switch (m) {
            case COMPASS -> "compass_16";
            case RECOVERY_COMPASS -> "recovery_compass_16";
            case CLOCK -> "clock_00";
            case CROSSBOW -> "crossbow_standby";
            case SHIELD -> null;
            default -> key;
        };
        return item == null ? "<aqua>⌂" : "<white><sprite:\"minecraft:items\":\"item/" + item + "\"></white>";
    }

    private void openMove(Player p, String name) {
        show(p, base("<aqua><bold>Pindahkan " + name + "?", "<gray>Lokasi lama akan diganti.", Material.ENDER_PEARL).build(),
            DialogType.confirmation(
                button("<green>Ya, pindahkan", "Pakai lokasi sekarang", (v, a) -> {
                    if (homes(p).contains(name)) {
                        data.set(p.getUniqueId() + "." + name, p.getLocation());
                        save();
                        msg(p, "<green>Lokasi " + name + " diperbarui.");
                    }
                    openMenu(p);
                }),
                button("<gray>Batal", "Kembali", (v, a) -> openHome(p, name))));
    }

    private void openRename(Player p, String old) {
        DialogBase base = base("<yellow><bold>Ganti Nama", "<gray>Huruf, angka, _ (maks 16)", Material.NAME_TAG)
            .inputs(List.of(DialogInput.text("name", mm("Nama baru")).maxLength(16).build()))
            .build();
        show(p, base, DialogType.confirmation(
            button("<green>Simpan", "Ganti nama", (v, a) -> rename(p, old, v.getText("name"))),
            button("<gray>Batal", "Kembali", (v, a) -> openHome(p, old))));
    }

    private void rename(Player p, String old, String input) {
        String name = input == null ? "" : input.toLowerCase(Locale.ROOT);
        Location l = location(p, old);
        if (l == null || !name.matches("[a-z0-9_]{1,16}") || name.matches("\\d+") || homes(p).contains(name)) {
            msg(p, "<red>Nama tidak valid atau sudah dipakai.");
            return;
        }
        boolean fav = favorites(p).contains(old);
        setFavorite(p, old, false);
        data.set(iconPath(p, name), data.getString(iconPath(p, old)));
        data.set(iconPath(p, old), null);
        String slots = "slots." + p.getUniqueId() + ".";
        data.set(slots + name, data.getInt(slots + old));
        data.set(slots + old, null);
        data.set(p.getUniqueId() + "." + old, null);
        data.set(p.getUniqueId() + "." + name, l);
        setFavorite(p, name, fav);
        save();
        openHome(p, name);
    }

    private void openDelete(Player p, String name) {
        show(p, base("<red><bold>Hapus " + name + "?", "<gray>Tidak bisa dibatalkan.", Material.TNT).build(),
            DialogType.confirmation(
                button("<red>Ya, hapus", "Hapus permanen", (v, a) -> {
                    setFavorite(p, name, false);
                    data.set(iconPath(p, name), null);
                    data.set("slots." + p.getUniqueId() + "." + name, null);
                    data.set(p.getUniqueId() + "." + name, null);
                    save();
                    openMenu(p);
                }),
                button("<gray>Batal", "Kembali", (v, a) -> openHome(p, name))));
    }

    private Map<Integer, String> slots(Player p) {
        Map<Integer, String> result = new TreeMap<>();
        List<String> without = new ArrayList<>();
        for (String name : homes(p)) {
            int slot = data.getInt("slots." + p.getUniqueId() + "." + name, 0);
            if (slot < 1 || result.containsKey(slot)) without.add(name);
            else result.put(slot, name);
        }
        int free = 1;
        for (String name : without) {
            while (result.containsKey(free)) free++;
            result.put(free, name);
            data.set("slots." + p.getUniqueId() + "." + name, free);
        }
        if (!without.isEmpty()) save();
        return result;
    }

    private String resolve(Player p, String arg) {
        if (homes(p).contains(arg)) return arg;
        return arg.matches("\\d{1,3}") ? slots(p).get(Integer.parseInt(arg)) : null;
    }

    private String unique(Player p, String wanted) {
        String name = wanted;
        for (int i = 2; homes(p).contains(name); i++) name = wanted + "_" + i;
        return name;
    }

    private void setHome(Player p, String[] args) {
        Map<Integer, String> slots = slots(p);
        boolean numbered = args.length > 0 && args[0].matches("\\d{1,3}");
        int slot = 1;
        if (numbered) slot = Integer.parseInt(args[0]);
        else while (slots.containsKey(slot)) slot++;
        if (slot < 1 || slot > limit()) {
            msg(p, "<red>Slot harus 1 sampai " + limit() + ".");
            return;
        }
        int index = numbered ? 1 : 0;
        String wanted = args.length > index ? args[index].toLowerCase(Locale.ROOT) : "home" + slot;
        if (!wanted.matches("[a-z0-9_]{1,13}") || wanted.matches("\\d+")) {
            msg(p, "<red>Nama 1-13 karakter: huruf, angka, _ (bukan angka saja).");
        } else if (slots.containsKey(slot)) {
            msg(p, "<red>Slot " + slot + " sudah berisi " + slots.get(slot) + ". Hapus dulu: /delhome " + slot);
        } else {
            create(p, unique(p, wanted), slot);
        }
    }

    private void create(Player p, String name, int slot) {
        if (slots(p).containsKey(slot)) {
            msg(p, "<red>Slot sudah terisi.");
            return;
        }
        data.set(p.getUniqueId() + "." + name, p.getLocation());
        data.set("slots." + p.getUniqueId() + "." + name, slot);
        save();
        msg(p, "<green>" + name + " disimpan di slot " + slot + ".");
    }

    private void teleport(Player p, String name) {
        Location target = location(p, name);
        if (target == null) msg(p, "<red>Home tidak ditemukan.");
        else travel(p, target, name);
    }

    private void travel(Player p, Location target, String label) {
        UUID id = p.getUniqueId();
        long wait = (cooldowns.getOrDefault(id, 0L) - System.currentTimeMillis() + 999) / 1000;
        if (wait > 0) { msg(p, "<red>Tunggu " + wait + " detik lagi."); return; }
        if (!teleporting.add(id)) { msg(p, "<red>Teleport sedang berjalan."); return; }

        Location start = p.getLocation();
        int[] left = {5};
        p.getScheduler().runAtFixedRate(this, task -> {
            if (!p.getWorld().equals(start.getWorld()) || p.getLocation().distanceSquared(start) > 0.5) {
                title(p, "<red><bold>BATAL", "<gray>Kamu bergerak");
            } else if (left[0] > 0) {
                title(p, "<gradient:#00e5ff:#b388ff><bold>" + left[0]--, "<gray>Teleport ke <white>" + label + "<gray>, jangan bergerak");
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, 1.5f);
                p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 40);
                return;
            } else {
                previous.put(id, p.getLocation());
                cooldowns.put(id, System.currentTimeMillis() + 5000L);
                p.teleportAsync(target).thenAccept(ok -> {
                    if (!ok) return;
                    title(p, "<green><bold>SAMPAI", "<gray>" + label);
                    p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1f);
                });
            }
            teleporting.remove(id);
            task.cancel();
        }, () -> teleporting.remove(id), 1L, 20L);
    }

    private static void title(Player p, String main, String sub) {
        p.showTitle(net.kyori.adventure.title.Title.title(mm(main), mm(sub),
            net.kyori.adventure.title.Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(250))));
    }

    private List<String> favorites(Player p) {
        return data.getStringList("favorites." + p.getUniqueId());
    }

    private void setFavorite(Player p, String name, boolean on) {
        List<String> list = new ArrayList<>(favorites(p));
        list.remove(name);
        if (on) list.add(name);
        data.set("favorites." + p.getUniqueId(), list);
        save();
    }

    private Set<String> homes(Player p) {
        ConfigurationSection s = data.getConfigurationSection(p.getUniqueId().toString());
        return s == null ? Set.of() : s.getKeys(false);
    }

    private Location location(Player p, String name) {
        if (!homes(p).contains(name)) return null;
        Location l = data.getLocation(p.getUniqueId() + "." + name);
        return l != null && l.isWorldLoaded() ? l : null;
    }

    private void save() {
        try { data.save(file); }
        catch (IOException e) { getLogger().severe("Gagal menyimpan: " + e.getMessage()); }
    }

    private static Component mm(String s) { return MM.deserialize(s); }

    private static void msg(Player p, String s) { p.sendMessage(mm("<dark_gray>[<aqua>Zuya<dark_gray>] " + s)); }

    private static DialogBase.Builder base(String title, String body, Material icon) {
        return DialogBase.builder(mm(title)).body(List.of(
            DialogBody.item(new ItemStack(icon))
                .showDecorations(false).showTooltip(false).build(),
            DialogBody.plainMessage(mm(body))));
    }

    private static ActionButton button(String label, String tip, DialogActionCallback cb) {
        return button(label, tip, 150, cb);
    }

    private static ActionButton button(String label, String tip, int width, DialogActionCallback cb) {
        ClickCallback.Options opts = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        return ActionButton.builder(mm(label)).tooltip(mm(tip)).width(width)
            .action(DialogAction.customClick(cb, opts)).build();
    }

    private static void show(Player p, DialogBase base, DialogType type) {
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }
}
