package com.eduproxx.gunguard;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Vector;

import java.util.*;

public class GunGuard extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String TEAM_PLAYERS_TITLE = ChatColor.DARK_GRAY + "Asignar Equipo (Admin)";
    private static final String TEAM_COLORS_TITLE = ChatColor.DARK_AQUA + "Elige el Color del Equipo";

    private NamespacedKey itemTypeKey, bulletTypeKey, pelletShotgunKey, grenadeTypeKey;
    private NamespacedKey playerTeamKey, holoTagKey, headUuidKey;

    private final Map<UUID, Long> fireCooldown = new HashMap<>();
    private final Map<UUID, String> selectedBullet = new HashMap<>();
    private final Map<UUID, UUID> adminSelectedPlayer = new HashMap<>();

    // Selección de esquinas y arenas guardadas en memoria
    private final Map<UUID, Location> pos1Map = new HashMap<>();
    private final Map<UUID, Location> pos2Map = new HashMap<>();
    private final Map<String, ArenaSnapshot> savedArenas = new HashMap<>();

    // Bloques especiales activos
    private final Set<Location> teamBlocks = new HashSet<>();
    private final Map<Location, CapturePoint> capturePoints = new HashMap<>();
    private final Map<Location, UUID> blockHolograms = new HashMap<>();

    // Identificadores
    private static final String GUN_PISTOL = "pistol";
    private static final String GUN_SNIPER = "sniper";
    private static final String GUN_SMG = "smg";
    private static final String GUN_SHOTGUN = "shotgun";

    private static final String BULLET_STUN = "bullet_stun";
    private static final String BULLET_STD = "bullet_std";
    private static final String BULLET_INSTA = "bullet_insta";

    private static final String ARMOR_HELMET = "armor_helmet";
    private static final String ARMOR_CHEST = "armor_chest";
    private static final String ARMOR_LEGS = "armor_legs";
    private static final String ARMOR_BOOTS = "armor_boots";
    private static final String SHIELD_RIOT = "riot_shield";

    private static final String GRENADE_FRAG = "grenade_frag";
    private static final String GRENADE_SLOW = "grenade_slow";
    private static final String GRENADE_FLASH = "grenade_flash";
    private static final String GRENADE_HEAL = "grenade_heal";

    private static final String BLOCK_TEAM = "team_block";
    private static final String BLOCK_CAPTURE = "capture_block";
    private static final String ITEM_WAND = "wand";

    private static final List<String> ALL_ITEMS = List.of(
            "pistol", "sniper", "smg", "shotgun",
            "bullet_stun", "bullet_std", "bullet_insta",
            "helmet", "chest", "legs", "boots", "shield",
            "grenade_frag", "grenade_slow", "grenade_flash", "grenade_heal",
            "team_block", "capture_block", "wand"
    );

    private static class CapturePoint {
        String ownerTeam = null;
        int progress = 0;
        String capturingTeam = null;
    }

    private static class ArenaSnapshot {
        final String worldName;
        final int minX, minY, minZ, maxX, maxY, maxZ;
        final Map<Long, BlockData> blocks = new HashMap<>();

        ArenaSnapshot(Location l1, Location l2) {
            this.worldName = l1.getWorld().getName();
            this.minX = Math.min(l1.getBlockX(), l2.getBlockX());
            this.minY = Math.min(l1.getBlockY(), l2.getBlockY());
            this.minZ = Math.min(l1.getBlockZ(), l2.getBlockZ());
            this.maxX = Math.max(l1.getBlockX(), l2.getBlockX());
            this.maxY = Math.max(l1.getBlockY(), l2.getBlockY());
            this.maxZ = Math.max(l1.getBlockZ(), l2.getBlockZ());
        }
    }

    @Override
    public void onEnable() {
        itemTypeKey = new NamespacedKey(this, "gg_item_type");
        bulletTypeKey = new NamespacedKey(this, "gg_bullet_type");
        pelletShotgunKey = new NamespacedKey(this, "gg_is_shotgun");
        grenadeTypeKey = new NamespacedKey(this, "gg_grenade_type");
        playerTeamKey = new NamespacedKey(this, "gg_player_team");
        holoTagKey = new NamespacedKey(this, "gg_hologram");
        headUuidKey = new NamespacedKey(this, "gg_head_uuid");

        setupScoreboardTeams();

        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("gg")).setExecutor(this);
        Objects.requireNonNull(getCommand("gg")).setTabCompleter(this);

        startCapturePointLoop();
        getLogger().info("GunGuard 2.0 (Completo) activado correctamente.");
    }

    @Override
    public void onDisable() {
        for (World world : Bukkit.getWorlds()) {
            for (TextDisplay td : world.getEntitiesByClass(TextDisplay.class)) {
                if (td.getPersistentDataContainer().has(holoTagKey, PersistentDataType.BYTE)) {
                    td.remove();
                }
            }
        }
        blockHolograms.clear();
    }

    private void setupScoreboardTeams() {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        for (String name : List.of("ROJO", "AZUL", "VERDE", "AMARILLO")) {
            Team team = sb.getTeam(name);
            if (team == null) team = sb.registerNewTeam(name);
            ChatColor col = getTeamColor(name);
            team.setColor(col);
            team.setPrefix(col + "[" + name + "] ");
            team.setAllowFriendlyFire(true); // Fuego amigo ACTIVADO
        }
    }

    // =========================================================================
    // 1. COMANDOS DE ADMINISTRADOR (/gg)
    // =========================================================================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("gunguard.admin")) {
            sender.sendMessage(ChatColor.RED + "No tienes permiso para usar este comando.");
            return true;
        }
        if (args.length < 1) {
            sender.sendMessage(ChatColor.YELLOW + "Uso: /gg <give|clear|win|pos1|pos2|arena> ...");
            return true;
        }

        String sub = args[0].toLowerCase();

        // /gg pos1 y /gg pos2
        if ((sub.equals("pos1") || sub.equals("pos2")) && sender instanceof Player p) {
            Location loc = p.getLocation().getBlock().getLocation();
            if (sub.equals("pos1")) pos1Map.put(p.getUniqueId(), loc);
            else pos2Map.put(p.getUniqueId(), loc);
            p.sendMessage(ChatColor.AQUA + "[GunGuard] " + sub.toUpperCase() + " guardada en: "
                    + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ());
            return true;
        }

        // /gg arena save <nombre> | /gg arena reset <nombre>
        if (sub.equals("arena") && args.length >= 3) {
            String action = args[1].toLowerCase();
            String arenaName = args[2].toLowerCase();

            if (action.equals("save") && sender instanceof Player p) {
                Location l1 = pos1Map.get(p.getUniqueId());
                Location l2 = pos2Map.get(p.getUniqueId());
                if (l1 == null || l2 == null || !l1.getWorld().equals(l2.getWorld())) {
                    p.sendMessage(ChatColor.RED + "Debes marcar pos1 y pos2 en el mismo mundo (usa la varita o /gg pos1 y /gg pos2).");
                    return true;
                }
                int vol = (Math.abs(l1.getBlockX() - l2.getBlockX()) + 1)
                        * (Math.abs(l1.getBlockY() - l2.getBlockY()) + 1)
                        * (Math.abs(l1.getBlockZ() - l2.getBlockZ()) + 1);
                if (vol > 250000) {
                    p.sendMessage(ChatColor.RED + "El área es demasiado grande (" + vol + " bloques). Máximo recomendado: 250,000.");
                    return true;
                }

                ArenaSnapshot snap = new ArenaSnapshot(l1, l2);
                World w = l1.getWorld();
                long idx = 0;
                for (int x = snap.minX; x <= snap.maxX; x++) {
                    for (int y = snap.minY; y <= snap.maxY; y++) {
                        for (int z = snap.minZ; z <= snap.maxZ; z++) {
                            snap.blocks.put(idx++, w.getBlockAt(x, y, z).getBlockData().clone());
                        }
                    }
                }
                savedArenas.put(arenaName, snap);
                p.sendMessage(ChatColor.GREEN + "[GunGuard] Arena '" + arenaName + "' guardada (" + vol + " bloques).");
                return true;
            }

            if (action.equals("reset")) {
                ArenaSnapshot snap = savedArenas.get(arenaName);
                if (snap == null) {
                    sender.sendMessage(ChatColor.RED + "No existe ninguna arena guardada llamada '" + arenaName + "'.");
                    return true;
                }
                World w = Bukkit.getWorld(snap.worldName);
                if (w == null) return true;

                long idx = 0;
                for (int x = snap.minX; x <= snap.maxX; x++) {
                    for (int y = snap.minY; y <= snap.maxY; y++) {
                        for (int z = snap.minZ; z <= snap.maxZ; z++) {
                            BlockData data = snap.blocks.get(idx++);
                            if (data != null) w.getBlockAt(x, y, z).setBlockData(data, false);
                        }
                    }
                }
                // Limpiar ítems tirados y proyectiles dentro del área
                for (Entity e : w.getEntities()) {
                    if (e instanceof Item || e instanceof Snowball || e instanceof ThrownPotion) {
                        Location el = e.getLocation();
                        if (el.getX() >= snap.minX && el.getX() <= snap.maxX + 1
                                && el.getY() >= snap.minY && el.getY() <= snap.maxY + 1
                                && el.getZ() >= snap.minZ && el.getZ() <= snap.maxZ + 1) {
                            e.remove();
                        }
                    }
                }
                sender.sendMessage(ChatColor.GREEN + "[GunGuard] ¡Arena '" + arenaName + "' restaurada por completo!");
                return true;
            }
            return true;
        }

        // /gg win <ROJO|AZUL|VERDE|AMARILLO>
        if (sub.equals("win") && args.length >= 2) {
            String team = args[1].toUpperCase();
            ChatColor col = getTeamColor(team);
            Bukkit.broadcastMessage(col + "" + ChatColor.BOLD + "==================================");
            Bukkit.broadcastMessage(col + "" + ChatColor.BOLD + "   ¡EL EQUIPO " + team + " HA GANADO!");
            Bukkit.broadcastMessage(col + "" + ChatColor.BOLD + "==================================");
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendTitle(col + "" + ChatColor.BOLD + "¡VICTORIA: " + team + "!",
                        ChatColor.YELLOW + "Fin de la partida", 10, 80, 20);
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
            }
            return true;
        }

        // /gg clear <jugador|@a>
        if (sub.equals("clear") && args.length >= 2) {
            List<Player> targets = resolveTargets(args[1]);
            for (Player p : targets) {
                int removed = clearGunGuardItems(p);
                p.sendMessage(ChatColor.GOLD + "[GunGuard] Se retiró tu equipamiento (" + removed + " ítems).");
            }
            sender.sendMessage(ChatColor.GREEN + "[GunGuard] Equipo retirado a " + targets.size() + " jugador(es).");
            return true;
        }

        // /gg give <jugador|@a> <item> [cantidad]
        if (sub.equals("give") && args.length >= 3) {
            List<Player> targets = resolveTargets(args[1]);
            String itemId = args[2].toLowerCase();
            int amount = 1;
            if (args.length >= 4) {
                try { amount = Math.max(1, Math.min(64, Integer.parseInt(args[3]))); }
                catch (NumberFormatException ignored) {}
            }
            ItemStack item = createItemById(itemId, amount);
            if (item == null) {
                sender.sendMessage(ChatColor.RED + "Ítem inválido. Opciones: " + String.join(", ", ALL_ITEMS));
                return true;
            }
            for (Player p : targets) {
                p.getInventory().addItem(item.clone()).values()
                        .forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
            }
            sender.sendMessage(ChatColor.GREEN + "[GunGuard] Entregado " + amount + "x " + itemId + " a " + targets.size() + " jugador(es).");
            return true;
        }

        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("give", "clear", "win", "pos1", "pos2", "arena");
        if (args.length == 2) {
            if (args[0].equalsIgnoreCase("arena")) return List.of("save", "reset");
            if (args[0].equalsIgnoreCase("win")) return List.of("ROJO", "AZUL", "VERDE", "AMARILLO");
            List<String> list = new ArrayList<>();
            list.add("@a");
            Bukkit.getOnlinePlayers().forEach(p -> list.add(p.getName()));
            return list;
        }
        if (args.length == 3) {
            if (args[0].equalsIgnoreCase("give")) return ALL_ITEMS;
            if (args[0].equalsIgnoreCase("arena")) return new ArrayList<>(savedArenas.keySet());
        }
        return List.of();
    }

    // =========================================================================
    // 2. VARITA DE SELECCIÓN DE ARENA (Clic izq. = pos1, Clic der. = pos2)
    // =========================================================================

    @EventHandler
    public void onWandUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        ItemStack hand = event.getItem();
        if (!ITEM_WAND.equals(getItemType(hand))) return;

        Player player = event.getPlayer();
        if (!player.hasPermission("gunguard.admin")) return;
        Block b = event.getClickedBlock();
        if (b == null) return;

        event.setCancelled(true);
        Location loc = b.getLocation();
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            pos1Map.put(player.getUniqueId(), loc);
            player.sendMessage(ChatColor.AQUA + "[GunGuard] POS1 fijada en: " + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ());
        } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            pos2Map.put(player.getUniqueId(), loc);
            player.sendMessage(ChatColor.AQUA + "[GunGuard] POS2 fijada en: " + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ());
        }
    }

    // =========================================================================
    // 3. BLOQUE DE REGISTRO DE EQUIPO (SOLO ADMIN) + CAPTURA 5x5
    // =========================================================================

    @EventHandler
    public void onSpecialBlockPlace(BlockPlaceEvent event) {
        String type = getItemType(event.getItemInHand());
        if (type == null) return;
        Location loc = event.getBlockPlaced().getLocation();
        if (BLOCK_TEAM.equals(type)) {
            teamBlocks.add(loc);
            spawnOrUpdateHolo(loc, ChatColor.GOLD + "" + ChatColor.BOLD + "GESTIÓN DE EQUIPOS\n" + ChatColor.GRAY + "(Solo Admin)");
            event.getPlayer().sendMessage(ChatColor.GREEN + "[GunGuard] Bloque de Equipos colocado.");
        } else if (BLOCK_CAPTURE.equals(type)) {
            capturePoints.put(loc, new CapturePoint());
            spawnOrUpdateHolo(loc, ChatColor.WHITE + "" + ChatColor.BOLD + "PUNTO DE CAPTURA (5x5)\n" + ChatColor.GRAY + "Neutral (0%)");
            event.getPlayer().sendMessage(ChatColor.AQUA + "[GunGuard] Punto de Captura 5x5 colocado.");
        }
    }

    @EventHandler
    public void onSpecialBlockBreak(BlockBreakEvent event) {
        Location loc = event.getBlock().getLocation();
        if (teamBlocks.remove(loc) || capturePoints.remove(loc) != null) {
            UUID holoId = blockHolograms.remove(loc);
            if (holoId != null) {
                Entity e = Bukkit.getEntity(holoId);
                if (e != null) e.remove();
            }
        }
    }

    @EventHandler
    public void onTeamBlockInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = event.getClickedBlock();
        if (b == null || !teamBlocks.contains(b.getLocation())) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.hasPermission("gunguard.admin")) {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                    new TextComponent(ChatColor.RED + "Solo un administrador puede asignar equipos."));
            return;
        }
        openAdminTeamPlayersMenu(player);
    }

    private void openAdminTeamPlayersMenu(Player admin) {
        Inventory inv = Bukkit.createInventory(null, 54, TEAM_PLAYERS_TITLE);
        int slot = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (slot >= 54) break;
            String curTeam = p.getPersistentDataContainer().get(playerTeamKey, PersistentDataType.STRING);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(p);
            meta.setDisplayName((curTeam != null ? getTeamColor(curTeam) + "[" + curTeam + "] " : ChatColor.GRAY + "[SIN EQUIPO] ") + p.getName());
            meta.setLore(List.of(ChatColor.YELLOW + "Clic para asignar equipo."));
            meta.getPersistentDataContainer().set(headUuidKey, PersistentDataType.STRING, p.getUniqueId().toString());
            head.setItemMeta(meta);
            inv.setItem(slot++, head);
        }
        admin.openInventory(inv);
    }

    @EventHandler
    public void onAdminTeamPlayersClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player admin)) return;
        if (!event.getView().getTitle().equals(TEAM_PLAYERS_TITLE)) return;
        event.setCancelled(true);

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() != Material.PLAYER_HEAD || !clicked.hasItemMeta()) return;
        String uuidStr = clicked.getItemMeta().getPersistentDataContainer().get(headUuidKey, PersistentDataType.STRING);
        if (uuidStr == null) return;

        adminSelectedPlayer.put(admin.getUniqueId(), UUID.fromString(uuidStr));
        openTeamColorMenu(admin);
    }

    private void openTeamColorMenu(Player admin) {
        Inventory inv = Bukkit.createInventory(null, 27, TEAM_COLORS_TITLE);
        inv.setItem(10, buildSimpleItem(Material.RED_WOOL, ChatColor.RED + "" + ChatColor.BOLD + "ROJO"));
        inv.setItem(12, buildSimpleItem(Material.BLUE_WOOL, ChatColor.BLUE + "" + ChatColor.BOLD + "AZUL"));
        inv.setItem(14, buildSimpleItem(Material.LIME_WOOL, ChatColor.GREEN + "" + ChatColor.BOLD + "VERDE"));
        inv.setItem(16, buildSimpleItem(Material.YELLOW_WOOL, ChatColor.YELLOW + "" + ChatColor.BOLD + "AMARILLO"));
        inv.setItem(22, buildSimpleItem(Material.BARRIER, ChatColor.GRAY + "Quitar de equipo"));
        admin.openInventory(inv);
    }

    @EventHandler
    public void onTeamColorClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player admin)) return;
        if (!event.getView().getTitle().equals(TEAM_COLORS_TITLE)) return;
        event.setCancelled(true);

        UUID targetId = adminSelectedPlayer.get(admin.getUniqueId());
        Player target = targetId != null ? Bukkit.getPlayer(targetId) : null;
        if (target == null) return;

        String chosen = switch (event.getRawSlot()) {
            case 10 -> "ROJO";
            case 12 -> "AZUL";
            case 14 -> "VERDE";
            case 16 -> "AMARILLO";
            case 22 -> "NONE";
            default -> null;
        };
        if (chosen == null) return;

        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        for (String tName : List.of("ROJO", "AZUL", "VERDE", "AMARILLO")) {
            Team t = sb.getTeam(tName);
            if (t != null) t.removeEntry(target.getName());
        }

        if (chosen.equals("NONE")) {
            target.getPersistentDataContainer().remove(playerTeamKey);
            admin.sendMessage(ChatColor.GRAY + "[GunGuard] " + target.getName() + " ya no tiene equipo.");
        } else {
            Team t = sb.getTeam(chosen);
            if (t != null) t.addEntry(target.getName());
            target.getPersistentDataContainer().set(playerTeamKey, PersistentDataType.STRING, chosen);
            ChatColor col = getTeamColor(chosen);
            admin.sendMessage(col + "[GunGuard] Asignaste a " + target.getName() + " al Equipo " + chosen + ".");
            target.sendMessage(col + "[GunGuard] ¡Un admin te asignó al Equipo " + chosen + "!");
        }
        admin.playSound(admin.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.2f);
        openAdminTeamPlayersMenu(admin);
    }

    private void startCapturePointLoop() {
        new BukkitRunnable() {
            @Override
            public void run() {
                for (Map.Entry<Location, CapturePoint> entry : capturePoints.entrySet()) {
                    Location loc = entry.getKey();
                    World world = loc.getWorld();
                    if (world == null) continue;
                    CapturePoint cp = entry.getValue();

                    Set<String> teamsInside = new HashSet<>();
                    List<Player> playersInside = new ArrayList<>();
                    double cx = loc.getBlockX() + 0.5;
                    double cy = loc.getBlockY() + 0.5;
                    double cz = loc.getBlockZ() + 0.5;

                    for (Player p : world.getPlayers()) {
                        if (p.getGameMode() == GameMode.SPECTATOR) continue;
                        String team = p.getPersistentDataContainer().get(playerTeamKey, PersistentDataType.STRING);
                        if (team == null) continue;

                        Location pl = p.getLocation();
                        if (Math.abs(pl.getX() - cx) <= 2.5
                                && Math.abs(pl.getZ() - cz) <= 2.5
                                && Math.abs(pl.getY() - cy) <= 3.0) {
                            teamsInside.add(team);
                            playersInside.add(p);
                        }
                    }

                    if (teamsInside.size() > 1) {
                        spawnOrUpdateHolo(loc, ChatColor.RED + "" + ChatColor.BOLD + "¡DISPUTADO!\n" + ChatColor.YELLOW + cp.progress + "%");
                        continue;
                    }

                    if (teamsInside.size() == 1) {
                        String activeTeam = teamsInside.iterator().next();
                        if (activeTeam.equals(cp.ownerTeam) && cp.progress >= 100) continue;

                        if (!activeTeam.equals(cp.capturingTeam)) {
                            cp.capturingTeam = activeTeam;
                            cp.progress = Math.max(0, cp.progress - 20);
                        } else {
                            cp.progress = Math.min(100, cp.progress + 10);
                        }

                        ChatColor col = getTeamColor(activeTeam);
                        if (cp.progress >= 100) {
                            cp.ownerTeam = activeTeam;
                            String capturer = playersInside.get(0).getName();
                            spawnOrUpdateHolo(loc, col + "" + ChatColor.BOLD + "CAPTURADO: " + activeTeam + "\n" + ChatColor.GRAY + "Por: " + capturer);
                            world.playSound(loc, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.2f);
                            Bukkit.broadcastMessage(col + "[GunGuard] ¡" + capturer + " capturó un punto para el Equipo " + activeTeam + "!");
                        } else {
                            spawnOrUpdateHolo(loc, col + "" + ChatColor.BOLD + "Capturando: " + activeTeam + "\n" + ChatColor.YELLOW + cp.progress + "%");
                            for (Player p : playersInside) {
                                p.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                                        new TextComponent(col + "Capturando punto: " + cp.progress + "%"));
                            }
                        }
                    }
                }
            }
        }.runTaskTimer(this, 20L, 20L);
    }

    // =========================================================================
    // 4. DISPARO DE ARMAS (Pistola, SMG, Sniper y Escopeta x5 perdigones)
    // =========================================================================

    @EventHandler
    public void onShoot(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack hand = event.getItem();
        String gunType = getItemType(hand);
        if (gunType == null) return;
        if (!List.of(GUN_PISTOL, GUN_SNIPER, GUN_SMG, GUN_SHOTGUN).contains(gunType)) return;

        event.setCancelled(true);
        Player player = event.getPlayer();

        // Shift + clic derecho -> cambiar tipo de bala seleccionada
        if (player.isSneaking()) {
            String current = selectedBullet.getOrDefault(player.getUniqueId(), BULLET_STD);
            String next = switch (current) {
                case BULLET_STD -> BULLET_STUN;
                case BULLET_STUN -> BULLET_INSTA;
                default -> BULLET_STD;
            };
            selectedBullet.put(player.getUniqueId(), next);
            String label = switch (next) {
                case BULLET_STUN -> ChatColor.AQUA + "Bala Aturdidora (Lentitud)";
                case BULLET_INSTA -> ChatColor.DARK_RED + "Bala Instakill";
                default -> ChatColor.WHITE + "Bala Estándar (3 corazones)";
            };
            player.playSound(player.getLocation(), Sound.BLOCK_LEVER_CLICK, 0.9f, 1.5f);
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                    new TextComponent(ChatColor.GOLD + "Munición: " + label));
            return;
        }

        long cooldownMs = switch (gunType) {
            case GUN_SMG -> 150L;
            case GUN_SNIPER -> 1200L;
            case GUN_SHOTGUN -> 900L;
            default -> 400L;
        };
        long now = System.currentTimeMillis();
        if (now - fireCooldown.getOrDefault(player.getUniqueId(), 0L) < cooldownMs) return;
        fireCooldown.put(player.getUniqueId(), now);

        String chosen = selectedBullet.getOrDefault(player.getUniqueId(), BULLET_STD);
        if (!consumeSpecificBullet(player, chosen)) {
            player.playSound(player.getLocation(), Sound.BLOCK_DISPENSER_FAIL, 0.8f, 1.4f);
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                    new TextComponent(ChatColor.RED + "No te quedan balas de ese tipo."));
            return;
        }

        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();

        if (gunType.equals(GUN_SHOTGUN)) {
            // 5 perdigones en cono con penetración de escudo
            Random rnd = new Random();
            for (int i = 0; i < 5; i++) {
                Vector spread = dir.clone().add(new Vector(
                        (rnd.nextDouble() - 0.5) * 0.22,
                        (rnd.nextDouble() - 0.5) * 0.16,
                        (rnd.nextDouble() - 0.5) * 0.22
                )).normalize().multiply(2.8);
                Snowball pellet = player.launchProjectile(Snowball.class, spread);
                pellet.getPersistentDataContainer().set(bulletTypeKey, PersistentDataType.STRING, chosen);
                pellet.getPersistentDataContainer().set(pelletShotgunKey, PersistentDataType.BYTE, (byte) 1);
            }
            player.getWorld().playSound(eye, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.6f);
        } else {
            double speed = gunType.equals(GUN_SNIPER) ? 4.8 : (gunType.equals(GUN_SMG) ? 2.8 : 3.4);
            Snowball bullet = player.launchProjectile(Snowball.class, dir.multiply(speed));
            bullet.setGravity(!gunType.equals(GUN_SNIPER));
            bullet.getPersistentDataContainer().set(bulletTypeKey, PersistentDataType.STRING, chosen);
            float pitch = gunType.equals(GUN_SNIPER) ? 0.5f : (gunType.equals(GUN_SMG) ? 1.8f : 1.2f);
            player.getWorld().playSound(eye, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.0f, pitch);
        }
        player.getWorld().spawnParticle(Particle.SMOKE, eye.clone().add(dir.multiply(0.8)), 5, 0.08, 0.08, 0.08, 0.01);
    }

    // =========================================================================
    // 5. IMPACTO DE BALAS, ESCUDO Y ARMADURA ANTIBALAS
    // =========================================================================

    @EventHandler
    public void onBulletHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Snowball bullet)) return;
        String bulletType = bullet.getPersistentDataContainer().get(bulletTypeKey, PersistentDataType.STRING);
        if (bulletType == null || !(event.getEntity() instanceof LivingEntity victim)) return;

        boolean isShotgun = bullet.getPersistentDataContainer().has(pelletShotgunKey, PersistentDataType.BYTE);

        // Escudo Antibalas
        if (victim instanceof Player pVictim && pVictim.isBlocking()) {
            boolean hasShield = SHIELD_RIOT.equals(getItemType(pVictim.getInventory().getItemInMainHand()))
                    || SHIELD_RIOT.equals(getItemType(pVictim.getInventory().getItemInOffHand()));
            if (hasShield) {
                if (isShotgun) {
                    // La escopeta penetra y desactiva el escudo 2 segundos
                    pVictim.setCooldown(Material.SHIELD, 40);
                    pVictim.getWorld().playSound(pVictim.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.0f, 0.9f);
                    pVictim.setVelocity(bullet.getVelocity().normalize().multiply(0.5));
                } else {
                    event.setCancelled(true);
                    pVictim.getWorld().playSound(pVictim.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1.2f, 0.7f);
                    pVictim.getWorld().spawnParticle(Particle.CRIT, pVictim.getLocation().add(0, 1.2, 0), 8, 0.2, 0.2, 0.2, 0.1);
                    return;
                }
            }
        }

        // Reducción por Armadura Antibalas (la escopeta reduce menos)
        double reduction = 0.0;
        if (victim instanceof Player pVictim) {
            PlayerInventory inv = pVictim.getInventory();
            double perPiece = isShotgun ? 0.10 : 0.20;
            if (ARMOR_HELMET.equals(getItemType(inv.getHelmet()))) reduction += perPiece;
            if (ARMOR_CHEST.equals(getItemType(inv.getChestplate()))) reduction += perPiece;
            if (ARMOR_LEGS.equals(getItemType(inv.getLeggings()))) reduction += perPiece;
            if (ARMOR_BOOTS.equals(getItemType(inv.getBoots()))) reduction += perPiece;
        }

        switch (bulletType) {
            case BULLET_STUN -> {
                event.setDamage(0.0);
                victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 2));
                victim.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0));
            }
            case BULLET_STD -> {
                double base = isShotgun ? 3.5 : 6.0;
                event.setDamage(Math.max(0.5, base * (1.0 - reduction)));
            }
            case BULLET_INSTA -> {
                if (reduction >= 0.80) event.setDamage(14.0);
                else if (reduction > 0.0) event.setDamage(20.0 * (1.0 - reduction) + 6.0);
                else event.setDamage(999.0);
            }
        }
    }

    // =========================================================================
    // 6. GRANADAS DE LARGO ALCANCE (Explosiva SÍ rompe bloques)
    // =========================================================================

    @EventHandler
    public void onGrenadeThrow(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof ThrownPotion potion)) return;
        String type = getItemType(potion.getItem());
        if (type == null || !type.startsWith("grenade_")) return;
        potion.setVelocity(potion.getVelocity().multiply(2.0));
        potion.getPersistentDataContainer().set(grenadeTypeKey, PersistentDataType.STRING, type);
    }

    @EventHandler
    public void onGrenadeHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof ThrownPotion potion)) return;
        String type = potion.getPersistentDataContainer().get(grenadeTypeKey, PersistentDataType.STRING);
        if (type == null) return;

        Location loc = potion.getLocation();
        World world = loc.getWorld();
        if (world == null) return;

        switch (type) {
            case GRENADE_FRAG -> {
                world.createExplosion(loc, 3.5f, false, true); // SÍ rompe bloques (usa /gg arena reset)
            }
            case GRENADE_SLOW -> {
                world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, loc, 45, 2.0, 1.0, 2.0, 0.05);
                for (Entity e : world.getNearbyEntities(loc, 5.0, 3.5, 5.0)) {
                    if (e instanceof LivingEntity l) {
                        l.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 120, 3));
                        l.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 0));
                    }
                }
            }
            case GRENADE_FLASH -> {
                world.spawnParticle(Particle.FLASH, loc, 3);
                world.playSound(loc, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.2f, 1.5f);
                for (Entity e : world.getNearbyEntities(loc, 6.0, 4.0, 6.0)) {
                    if (e instanceof LivingEntity l) {
                        l.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 100, 1));
                    }
                }
            }
            case GRENADE_HEAL -> {
                world.spawnParticle(Particle.HEART, loc, 20, 2.0, 1.0, 2.0, 0.1);
                for (Entity e : world.getNearbyEntities(loc, 5.0, 3.5, 5.0)) {
                    if (e instanceof LivingEntity l) {
                        l.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 120, 1));
                    }
                }
            }
        }
    }

    // =========================================================================
    // FÁBRICA DE ÍTEMS Y UTILIDADES
    // =========================================================================

    private ItemStack createItemById(String id, int amount) {
        return switch (id) {
            case "pistol" -> buildItem(Material.IRON_HORSE_ARMOR, GUN_PISTOL, amount, ChatColor.GOLD + "Pistola Táctica", "Shift+clic der.: Cambiar bala");
            case "sniper" -> buildItem(Material.CROSSBOW, GUN_SNIPER, amount, ChatColor.DARK_RED + "Rifle Francotirador", "Alta velocidad | Shift+clic der.: Bala");
            case "smg" -> buildItem(Material.GOLDEN_HORSE_ARMOR, GUN_SMG, amount, ChatColor.YELLOW + "Subfusil Rápido", "Ráfaga rápida | Shift+clic der.: Bala");
            case "shotgun" -> buildItem(Material.DIAMOND_HORSE_ARMOR, GUN_SHOTGUN, amount, ChatColor.RED + "Escopeta Táctica", "5 perdigones | Rompe escudos (2s)");
            case "bullet_stun" -> buildItem(Material.SNOWBALL, BULLET_STUN, amount, ChatColor.AQUA + "Bala Aturdidora", "No mata. Lentitud III + Ceguera.");
            case "bullet_std" -> buildItem(Material.IRON_NUGGET, BULLET_STD, amount, ChatColor.WHITE + "Bala Estándar", "Daño: 3 corazones (6.0).");
            case "bullet_insta" -> buildItem(Material.NETHERITE_SCRAP, BULLET_INSTA, amount, ChatColor.DARK_RED + "Bala Instakill", "Mata de 1 disparo.");
            case "helmet" -> buildItem(Material.NETHERITE_HELMET, ARMOR_HELMET, amount, ChatColor.BLUE + "Casco Antibalas", "Reduce daño de balas -20%.");
            case "chest" -> buildItem(Material.NETHERITE_CHESTPLATE, ARMOR_CHEST, amount, ChatColor.BLUE + "Chaleco Antibalas", "Reduce daño de balas -20%.");
            case "legs" -> buildItem(Material.NETHERITE_LEGGINGS, ARMOR_LEGS, amount, ChatColor.BLUE + "Pantalones Antibalas", "Reduce daño de balas -20%.");
            case "boots" -> buildItem(Material.NETHERITE_BOOTS, ARMOR_BOOTS, amount, ChatColor.BLUE + "Botas Antibalas", "Reduce daño de balas -20%.");
            case "shield" -> buildItem(Material.SHIELD, SHIELD_RIOT, amount, ChatColor.AQUA + "Escudo Antibalas", "Bloquea balas (vulnerable a Escopeta).");
            case "grenade_frag" -> buildGrenade(GRENADE_FRAG, amount, Color.RED, ChatColor.RED + "Granada Explosiva", "Alcance x2. Destruye bloques.");
            case "grenade_slow" -> buildGrenade(GRENADE_SLOW, amount, Color.GRAY, ChatColor.GRAY + "Granada Ralentizadora", "Alcance x2. Humo + Lentitud IV.");
            case "grenade_flash" -> buildGrenade(GRENADE_FLASH, amount, Color.WHITE, ChatColor.WHITE + "Granada Cegadora", "Alcance x2. Ceguera en área.");
            case "grenade_heal" -> buildGrenade(GRENADE_HEAL, amount, Color.LIME, ChatColor.GREEN + "Granada Curativa", "Alcance x2. Regeneración II en área.");
            case "team_block" -> buildItem(Material.LODESTONE, BLOCK_TEAM, amount, ChatColor.GOLD + "Bloque de Equipos (Admin)", "Clic der. para asignar equipos.");
            case "capture_block" -> buildItem(Material.BEACON, BLOCK_CAPTURE, amount, ChatColor.AQUA + "Punto de Captura (5x5)", "Anuncia jugador y equipo.");
            case "wand" -> buildItem(Material.BLAZE_ROD, ITEM_WAND, amount, ChatColor.LIGHT_PURPLE + "Varita de Arena", "Clic izq.: POS1 | Clic der.: POS2");
            default -> null;
        };
    }

    private List<Player> resolveTargets(String arg) {
        if (arg.equalsIgnoreCase("@a")) return new ArrayList<>(Bukkit.getOnlinePlayers());
        Player p = Bukkit.getPlayerExact(arg);
        return p != null ? List.of(p) : List.of();
    }

    private int clearGunGuardItems(Player player) {
        PlayerInventory inv = player.getInventory();
        int removed = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            if (getItemType(inv.getItem(i)) != null) { inv.setItem(i, null); removed++; }
        }
        if (getItemType(inv.getHelmet()) != null) { inv.setHelmet(null); removed++; }
        if (getItemType(inv.getChestplate()) != null) { inv.setChestplate(null); removed++; }
        if (getItemType(inv.getLeggings()) != null) { inv.setLeggings(null); removed++; }
        if (getItemType(inv.getBoots()) != null) { inv.setBoots(null); removed++; }
        if (getItemType(inv.getItemInOffHand()) != null) { inv.setItemInOffHand(null); removed++; }
        return removed;
    }

    private boolean consumeSpecificBullet(Player player, String bulletType) {
        if (player.getGameMode() == GameMode.CREATIVE) return true;
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (bulletType.equals(getItemType(item))) {
                if (item.getAmount() > 1) item.setAmount(item.getAmount() - 1);
                else player.getInventory().setItem(i, null);
                return true;
            }
        }
        return false;
    }

    private void spawnOrUpdateHolo(Location blockLoc, String text) {
        UUID oldId = blockHolograms.get(blockLoc);
        if (oldId != null) {
            Entity e = Bukkit.getEntity(oldId);
            if (e instanceof TextDisplay td && !td.isDead()) {
                td.setText(text);
                return;
            }
        }
        TextDisplay td = (TextDisplay) blockLoc.getWorld().spawnEntity(blockLoc.clone().add(0.5, 1.6, 0.5), EntityType.TEXT_DISPLAY);
        td.setText(text);
        td.setBillboard(Display.Billboard.CENTER);
        td.getPersistentDataContainer().set(holoTagKey, PersistentDataType.BYTE, (byte) 1);
        blockHolograms.put(blockLoc, td.getUniqueId());
    }

    private ChatColor getTeamColor(String team) {
        return switch (team) {
            case "ROJO" -> ChatColor.RED;
            case "AZUL" -> ChatColor.BLUE;
            case "VERDE" -> ChatColor.GREEN;
            case "AMARILLO" -> ChatColor.YELLOW;
            default -> ChatColor.WHITE;
        };
    }

    private ItemStack buildItem(Material mat, String typeId, int amount, String name, String lore) {
        ItemStack item = new ItemStack(mat, amount);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(List.of(ChatColor.GRAY + lore));
        meta.getPersistentDataContainer().set(itemTypeKey, PersistentDataType.STRING, typeId);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildSimpleItem(Material mat, String name) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildGrenade(String typeId, int amount, Color color, String name, String lore) {
        ItemStack item = new ItemStack(Material.SPLASH_POTION, amount);
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setColor(color);
        meta.setDisplayName(name);
        meta.setLore(List.of(ChatColor.GRAY + lore));
        meta.getPersistentDataContainer().set(itemTypeKey, PersistentDataType.STRING, typeId);
        item.setItemMeta(meta);
        return item;
    }

    private String getItemType(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(itemTypeKey, PersistentDataType.STRING);
    }
}
