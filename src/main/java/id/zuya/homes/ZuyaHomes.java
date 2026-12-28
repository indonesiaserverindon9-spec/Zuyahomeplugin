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
        } else if (args.length > 0) {
            teleport(p, args[0].toLowerCase(Locale.ROOT));
        } else {
            openMenu(p);
        }
        return true;
    }

    private void openMenu(Player p) {
        Set<String> homes = homes(p);
        List<ActionButton> buttons = new ArrayList<>();
        for (String name : homes) {
            buttons.add(button("<aqua>⌂ " + name, "Kelola home ini", (v, a) -> openHome(p, name)));
        }
        buttons.add(button("<green>✚ Home baru", "Simpan lokasi sekarang", (v, a) -> openCreate(p)));

        show(p, base("<gradient:#00e5ff:#b388ff><bold>ZUYA HOMES",
                "<gray>Slot terpakai\n<aqua>" + "■".repeat(homes.size()) + "<dark_gray>"
                    + "■".repeat(Math.max(0, getConfig().getInt("max-homes") - homes.size()))
                    + " <white>" + homes.size() + "/" + getConfig().getInt("max-homes"), Material.COMPASS).build(),
            DialogType.multiAction(buttons).columns(2)
                .exitAction(ActionButton.builder(mm("<red>Tutup")).build()).build());
    }

    private void openHome(Player p, String name) {
        Location l = location(p, name);
        if (l == null) { openMenu(p); return; }
        String info = "<gray>Dunia: <white>" + l.getWorld().getName()
            + "\n<gray>XYZ: <white>" + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ();
        show(p, base("<gradient:#00e5ff:#b388ff><bold>" + name, info, Material.RED_BED).build(),
            DialogType.multiAction(List.of(
                button("<green>➤ Teleport", "Pergi ke sini", (v, a) -> teleport(p, name)),
                button("<red>✖ Hapus", "Hapus home", (v, a) -> openDelete(p, name))
            )).columns(2).exitAction(button("<gray>← Kembali", "Ke menu", (v, a) -> openMenu(p))).build());
    }

    private void openDelete(Player p, String name) {
        show(p, base("<red><bold>Hapus " + name + "?", "<gray>Tidak bisa dibatalkan.", Material.TNT).build(),
            DialogType.confirmation(
                button("<red>Ya, hapus", "Hapus permanen", (v, a) -> {
                    data.set(p.getUniqueId() + "." + name, null);
                    save();
                    openMenu(p);
                }),
                button("<gray>Batal", "Kembali", (v, a) -> openHome(p, name))));
    }

    private void openCreate(Player p) {
        DialogBase base = base("<green><bold>Home Baru", "<gray>Huruf, angka, _ (maks 16)", Material.OAK_SIGN)
            .inputs(List.of(DialogInput.text("name", mm("Nama home")).maxLength(16).build()))
            .build();
        show(p, base, DialogType.confirmation(
            button("<green>Simpan", "Simpan lokasi", (v, a) -> create(p, v.getText("name"))),
            button("<gray>Batal", "Kembali", (v, a) -> openMenu(p))));
    }

    private void create(Player p, String input) {
        String name = input == null ? "" : input.toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_]{1,16}")) {
            msg(p, "<red>Nama tidak valid.");
        } else if (homes(p).contains(name)) {
            msg(p, "<red>Nama sudah dipakai.");
        } else if (homes(p).size() >= getConfig().getInt("max-homes")) {
            msg(p, "<red>Slot home penuh.");
        } else {
            data.set(p.getUniqueId() + "." + name, p.getLocation());
            save();
            msg(p, "<green>Home " + name + " disimpan.");
            openMenu(p);
        }
    }

    private void teleport(Player p, String name) {
        Location target = location(p, name);
        if (target == null) { msg(p, "<red>Home tidak ditemukan."); return; }
        if (!teleporting.add(p.getUniqueId())) { msg(p, "<red>Teleport sedang berjalan."); return; }

        Location start = p.getLocation();
        int delay = Math.max(0, getConfig().getInt("teleport-delay"));
        msg(p, "<yellow>Teleport dalam " + delay + " detik, jangan bergerak.");
        p.getScheduler().runDelayed(this, task -> {
            teleporting.remove(p.getUniqueId());
            if (!p.getWorld().equals(start.getWorld()) || p.getLocation().distanceSquared(start) > 0.5) {
                msg(p, "<red>Teleport batal karena kamu bergerak.");
            } else {
                p.teleportAsync(target);
            }
        }, () -> teleporting.remove(p.getUniqueId()), Math.max(1, delay * 20L));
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
        ClickCallback.Options opts = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        return ActionButton.builder(mm(label)).tooltip(mm(tip)).width(150)
            .action(DialogAction.customClick(cb, opts)).build();
    }

    private static void show(Player p, DialogBase base, DialogType type) {
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }
}
