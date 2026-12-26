package com.aelion.plugins.signs.command;

import com.aelion.plugins.signs.config.SignsConfig;
import com.aelion.plugins.signs.model.ManagedSign;
import com.aelion.plugins.signs.platform.SignsPlatform;
import com.aelion.plugins.signs.runtime.SignWallService;
import com.aelion.plugins.signs.store.SignStore;
import com.aelion.plugins.signs.util.Strings;
import com.aelion.plugins.signs.wizard.SignWallWizard;
import com.aelion.plugins.signs.wizard.WizardMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

public final class SignsCommand implements CommandExecutor, TabCompleter {

    private static final List<String> ROOT_SUBCOMMANDS = Arrays.asList(
            "create", "wizard", "layout", "layouts", "remove", "removeall", "cleanup", "reload", "debug"
    );

    private static final List<String> WIZARD_CONTROL_SUBCOMMANDS = Arrays.asList(
            "confirm", "undo", "cancel", "status", "mode", "layout"
    );

    private final SignStore store;
    private final SignWallService wall;
    private final SignsPlatform platform;
    private final SignWallWizard wizard;
    private final Runnable reloadAction;

    public SignsCommand(
            SignStore store,
            SignWallService wall,
            SignsPlatform platform,
            SignWallWizard wizard,
            Runnable reloadAction
    ) {
        this.store = store;
        this.wall = wall;
        this.platform = platform;
        this.wizard = wizard;
        this.reloadAction = reloadAction;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("aelion.signs.admin")) {
            platform.sendMessage(sender, "&cMissing permission aelion.signs.admin");
            return true;
        }
        if (args.length == 0) {
            platform.sendMessage(sender,
                    "&e/" + label + " create <group> [filter] [layout=<name>] &7| wizard <group> [layout] | layout <name> | layouts | remove | removeall | cleanup [world] | reload | debug [group]");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("create".equals(sub)) {
            create(sender, args);
        } else if ("wizard".equals(sub)) {
            wizard(sender, label, args);
        } else if ("layout".equals(sub)) {
            setSignLayout(sender, args);
        } else if ("layouts".equals(sub)) {
            listLayouts(sender);
        } else if ("remove".equals(sub)) {
            remove(sender);
        } else if ("removeall".equals(sub)) {
            int n = store.removeAll();
            store.save();
            wall.onSignsChanged();
            platform.sendMessage(sender, "&aRemoved &f" + n + " &asigns");
        } else if ("cleanup".equals(sub)) {
            cleanup(sender, args);
        } else if ("reload".equals(sub)) {
            reloadAction.run();
            platform.sendMessage(sender, "&aSigns config and store reloaded");
        } else if ("debug".equals(sub)) {
            String group = args.length >= 2 ? args[1] : null;
            for (String line : wall.debugLines(group)) {
                platform.sendMessage(sender, line);
            }
        } else {
            platform.sendMessage(sender, "&cUnknown subcommand. Use create|wizard|layout|layouts|remove|removeall|cleanup|reload|debug");
        }
        return true;
    }

    private void create(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            platform.sendMessage(sender, "&cPlayers only");
            return;
        }
        Player player = (Player) sender;
        if (args.length < 2) {
            platform.sendMessage(sender, "&cUsage: /aesign create <group> [filter] [layout=<name>]");
            return;
        }
        Block target = platform.getTargetBlock(player, 6);
        if (target == null || !(target.getState() instanceof Sign)) {
            platform.sendMessage(sender, "&cLook at a sign within 6 blocks");
            return;
        }
        String group = args[1];
        String filter = null;
        String layout = null;
        for (int i = 2; i < args.length; i++) {
            String token = args[i];
            String lower = token.toLowerCase(Locale.ROOT);
            if (lower.startsWith("layout=")) {
                layout = token.substring("layout=".length());
            } else if (lower.startsWith("--layout=")) {
                layout = token.substring("--layout=".length());
            } else if (lower.startsWith("filter=")) {
                filter = token.substring("filter=".length());
            } else if (filter == null) {
                if (!"-".equals(token)) {
                    filter = token;
                }
            } else if (layout == null) {
                layout = token;
            }
        }
        if (!validateLayoutOrNotify(sender, layout)) {
            return;
        }

        ManagedSign existing = store.getAt(
                target.getWorld().getName(),
                target.getX(),
                target.getY(),
                target.getZ()
        );
        if (existing != null) {
            platform.sendMessage(sender, "&cThat sign is already registered for &e" + existing.targetGroup());
            return;
        }
        ManagedSign created = ManagedSign.fromLocation(target.getLocation(), group, filter, layout);
        store.put(created);
        store.save();
        wall.invalidateSign(created.key());
        wall.onSignsChanged();
        platform.sendMessage(
                sender,
                "&aCreated sign for group &e" + group
                        + (created.layoutName() == null ? "" : " &7[layout: &f" + created.layoutName() + "&7]")
        );
    }

    private void wizard(CommandSender sender, String label, String[] args) {
        if (!(sender instanceof Player)) {
            platform.sendMessage(sender, "&cPlayers only");
            return;
        }
        if (wizard == null) {
            platform.sendMessage(sender, "&cWizard unavailable");
            return;
        }
        Player player = (Player) sender;
        if (args.length < 2) {
            platform.sendMessage(
                    sender,
                    "&eUsage: /" + label + " wizard <group> [layout] [grid|click] &7| confirm | undo | cancel | mode <grid|click> | layout <name> | status"
            );
            return;
        }

        String arg1 = args[1];
        String sub = arg1.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();

        if ("confirm".equals(sub) || "finish".equals(sub) || "done".equals(sub)) {
            wizard.sendFeedback(player, wizard.confirm(player.getUniqueId()));
            return;
        }
        if ("undo".equals(sub)) {
            wizard.sendFeedback(player, wizard.undo(player.getUniqueId(), now));
            return;
        }
        if ("cancel".equals(sub) || "stop".equals(sub) || "abort".equals(sub)) {
            wizard.sendFeedback(player, wizard.cancel(player.getUniqueId()));
            return;
        }
        if ("status".equals(sub)) {
            wizard.sendFeedback(player, wizard.status(player.getUniqueId()));
            return;
        }
        if ("mode".equals(sub)) {
            if (args.length < 3) {
                platform.sendMessage(sender, "&cUsage: /" + label + " wizard mode <grid|click>");
                return;
            }
            WizardMode mode = "click".equalsIgnoreCase(args[2]) ? WizardMode.CLICK : WizardMode.GRID;
            wizard.sendFeedback(player, wizard.setMode(player.getUniqueId(), mode, now));
            return;
        }
        if ("layout".equals(sub)) {
            if (args.length < 3) {
                platform.sendMessage(sender, "&cUsage: /" + label + " wizard layout <name|default>");
                return;
            }
            wizard.sendFeedback(player, wizard.setLayout(player.getUniqueId(), args[2], now));
            return;
        }

        // Start a new wizard session: /signs wizard <group> [layout=<name>|<layout>|click|grid|filter=<filter>]
        String group = arg1;
        String layout = null;
        String filter = null;
        WizardMode mode = WizardMode.GRID;
        for (int i = 2; i < args.length; i++) {
            String token = args[i];
            String lower = token.toLowerCase(Locale.ROOT);
            if ("click".equals(lower)) {
                mode = WizardMode.CLICK;
            } else if ("grid".equals(lower) || "box".equals(lower)) {
                mode = WizardMode.GRID;
            } else if (lower.startsWith("layout=")) {
                layout = token.substring("layout=".length());
            } else if (lower.startsWith("--layout=")) {
                layout = token.substring("--layout=".length());
            } else if (lower.startsWith("filter=")) {
                filter = token.substring("filter=".length());
            } else if (layout == null) {
                layout = token;
            } else if (filter == null) {
                filter = token;
            }
        }
        if (!validateLayoutOrNotify(sender, layout)) {
            return;
        }
        wizard.sendFeedback(
                player,
                wizard.startSession(player.getUniqueId(), group, layout, filter, mode, now)
        );
    }

    private void setSignLayout(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            platform.sendMessage(sender, "&cPlayers only");
            return;
        }
        if (args.length < 2) {
            platform.sendMessage(sender, "&cUsage: /aesign layout <name|default>");
            return;
        }
        Player player = (Player) sender;
        Block target = platform.getTargetBlock(player, 6);
        if (target == null) {
            platform.sendMessage(sender, "&cLook at a registered sign within 6 blocks");
            return;
        }
        ManagedSign existing = store.getAt(
                target.getWorld().getName(),
                target.getX(),
                target.getY(),
                target.getZ()
        );
        if (existing == null) {
            platform.sendMessage(sender, "&cThat block is not a managed sign");
            return;
        }
        String layout = args[1];
        if (!validateLayoutOrNotify(sender, layout)) {
            return;
        }
        ManagedSign updated = existing.withLayout(layout);
        store.put(updated);
        store.save();
        wall.invalidateSign(updated.key());
        wall.onSignsChanged();
        platform.sendMessage(
                sender,
                "&aUpdated sign layout to &e"
                        + (updated.layoutName() == null ? SignsConfig.DEFAULT_LAYOUT : updated.layoutName())
        );
    }

    private void listLayouts(CommandSender sender) {
        platform.sendMessage(sender, "&6Available sign layouts: &f" + String.join(", ", wall.availableLayoutNames()));
    }

    private boolean validateLayoutOrNotify(CommandSender sender, String layout) {
        if (Strings.isBlank(layout)
                || SignsConfig.DEFAULT_LAYOUT.equalsIgnoreCase(layout)
                || "-".equals(layout)
                || "none".equalsIgnoreCase(layout)) {
            return true;
        }
        SignsConfig cfg = wall.config();
        if (cfg != null && !cfg.hasTemplate(layout)) {
            platform.sendMessage(
                    sender,
                    "&cUnknown layout &e" + layout + "&c. Available: &f" + String.join(", ", wall.availableLayoutNames())
            );
            return false;
        }
        return true;
    }

    private void remove(CommandSender sender) {
        if (!(sender instanceof Player)) {
            platform.sendMessage(sender, "&cPlayers only");
            return;
        }
        Player player = (Player) sender;
        Block target = platform.getTargetBlock(player, 6);
        if (target == null) {
            platform.sendMessage(sender, "&cLook at a registered sign");
            return;
        }
        String key = target.getWorld().getName() + ":" + target.getX() + ":" + target.getY() + ":" + target.getZ();
        if (!store.remove(key)) {
            platform.sendMessage(sender, "&cThat block is not a managed sign");
            return;
        }
        store.save();
        wall.onSignsChanged();
        platform.sendMessage(sender, "&aRemoved managed sign");
    }

    private void cleanup(CommandSender sender, String[] args) {
        String world = args.length >= 2
                ? args[1]
                : (sender instanceof Player ? ((Player) sender).getWorld().getName() : null);
        if (world == null) {
            platform.sendMessage(sender, "&cUsage: /aesign cleanup <world>");
            return;
        }
        int n = store.removeWorld(world);
        store.save();
        wall.onSignsChanged();
        platform.sendMessage(sender, "&aRemoved &f" + n + " &asigns in &e" + world);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("aelion.signs.admin")) {
            return new ArrayList<String>();
        }
        if (args.length == 1) {
            return filterPrefix(ROOT_SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if ("create".equals(sub)) {
            if (args.length == 2) {
                return filterPrefix(wall.availableGroupNames(), args[1]);
            }
            if (args.length >= 3) {
                List<String> layoutHints = new ArrayList<String>();
                for (String name : wall.availableLayoutNames()) {
                    layoutHints.add("layout=" + name);
                }
                return filterPrefix(layoutHints, args[args.length - 1]);
            }
        } else if ("wizard".equals(sub)) {
            if (args.length == 2) {
                List<String> combined = new ArrayList<String>(WIZARD_CONTROL_SUBCOMMANDS);
                combined.addAll(wall.availableGroupNames());
                return filterPrefix(combined, args[1]);
            }
            if (args.length == 3) {
                String wsub = args[1].toLowerCase(Locale.ROOT);
                if ("mode".equals(wsub)) {
                    return filterPrefix(Arrays.asList("grid", "click"), args[2]);
                }
                if ("layout".equals(wsub)) {
                    return filterPrefix(wall.availableLayoutNames(), args[2]);
                }
                List<String> opts = new ArrayList<String>(wall.availableLayoutNames());
                opts.add("grid");
                opts.add("click");
                return filterPrefix(opts, args[2]);
            }
            if (args.length == 4) {
                return filterPrefix(Arrays.asList("grid", "click"), args[3]);
            }
        } else if ("layout".equals(sub) && args.length == 2) {
            return filterPrefix(wall.availableLayoutNames(), args[1]);
        } else if ("debug".equals(sub) && args.length == 2) {
            return filterPrefix(wall.availableGroupNames(), args[1]);
        }
        return new ArrayList<String>();
    }

    private static List<String> filterPrefix(Collection<String> candidates, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<String>();
        for (String candidate : candidates) {
            if (candidate != null && candidate.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(candidate);
            }
        }
        return out;
    }
}
