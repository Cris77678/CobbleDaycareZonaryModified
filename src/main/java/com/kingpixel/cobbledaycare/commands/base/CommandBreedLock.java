package com.kingpixel.cobbledaycare.commands.base;

import com.cobblemon.mod.common.command.argument.PartySlotArgumentType;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.kingpixel.cobbledaycare.CobbleDaycare;
import com.kingpixel.cobbleutils.Model.CobbleUtilsTags;
import com.kingpixel.cobbleutils.api.PermissionApi;
import com.kingpixel.cobbleutils.util.PlayerUtils;
import com.kingpixel.cobbleutils.util.PokemonUtils;
import com.kingpixel.cobbleutils.util.TypeMessage;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.Collection;
import java.util.List;

/**
 * Allows players to permanently lock a Pokémon's breedability.
 * Once locked, only players with cobbledaycare.breedlock.remove can unlock it.
 */
public class CommandBreedLock {

  // NBT tag that marks the lock as permanent (player-set, irreversible without permission)
  public static final String BREED_LOCK_TAG = "cobbledaycare_breedlock";

  public static void register(CommandDispatcher<ServerCommandSource> dispatcher,
                               LiteralArgumentBuilder<ServerCommandSource> base) {

    var breedLockLiteral = CommandManager.literal("breedlock")
      .requires(source -> PermissionApi.hasPermission(source,
        List.of("cobbledaycare.user", "cobbledaycare.breedlock", "cobbledaycare.admin"), 2))

      // /daycare breedlock  →  open the GUI selector
      .executes(context -> {
        if (!context.getSource().isExecutedByPlayer()) return 0;
        ServerPlayerEntity player = context.getSource().getPlayer();
        if (player == null) return 0;
        CobbleDaycare.language.getBreedLockMenu().open(player, 0);
        return 1;
      })

      // /daycare breedlock <slot>  →  lock your own Pokémon
      .then(
        CommandManager.argument("slot", PartySlotArgumentType.Companion.partySlot())
          .executes(context -> {
            if (!context.getSource().isExecutedByPlayer()) return 0;
            ServerPlayerEntity player = context.getSource().getPlayer();
            if (player == null) return 0;

            Pokemon pokemon = PartySlotArgumentType.Companion.getPokemonOf(context, "slot", player);
            if (pokemon == null) return 0;

            return lock(player, pokemon, player);
          })

          // /daycare breedlock <slot> <players>  →  admin locks another player's Pokémon
          .then(
            CommandManager.argument("player", EntityArgumentType.players())
              .requires(source -> PermissionApi.hasPermission(source,
                List.of("cobbledaycare.admin", "cobbledaycare.breedlock.other"), 2))
              .executes(context -> {
                ServerPlayerEntity staff = context.getSource().isExecutedByPlayer()
                  ? context.getSource().getPlayer() : null;
                Collection<ServerPlayerEntity> targets =
                  EntityArgumentType.getPlayers(context, "player");

                for (ServerPlayerEntity target : targets) {
                  Pokemon pokemon = PartySlotArgumentType.Companion.getPokemonOf(context, "slot", target);
                  if (pokemon == null) continue;
                  lock(staff, pokemon, target);
                }
                return 1;
              })
          )
      )

      // /daycare breedlock remove <slot>  →  remove the lock (requires permission)
      .then(
        CommandManager.literal("remove")
          .requires(source -> PermissionApi.hasPermission(source,
            List.of("cobbledaycare.admin", "cobbledaycare.breedlock.remove"), 2))
          .then(
            CommandManager.argument("slot", PartySlotArgumentType.Companion.partySlot())
              .executes(context -> {
                if (!context.getSource().isExecutedByPlayer()) return 0;
                ServerPlayerEntity player = context.getSource().getPlayer();
                if (player == null) return 0;

                Pokemon pokemon = PartySlotArgumentType.Companion.getPokemonOf(context, "slot", player);
                if (pokemon == null) return 0;

                return unlock(player, pokemon, player);
              })
              .then(
                CommandManager.argument("player", EntityArgumentType.players())
                  .executes(context -> {
                    ServerPlayerEntity staff = context.getSource().isExecutedByPlayer()
                      ? context.getSource().getPlayer() : null;
                    Collection<ServerPlayerEntity> targets =
                      EntityArgumentType.getPlayers(context, "player");

                    for (ServerPlayerEntity target : targets) {
                      Pokemon pokemon = PartySlotArgumentType.Companion.getPokemonOf(context, "slot", target);
                      if (pokemon == null) continue;
                      unlock(staff, pokemon, target);
                    }
                    return 1;
                  })
              )
          )
      );

    dispatcher.register(breedLockLiteral);
    dispatcher.register(base.then(breedLockLiteral));
  }

  /**
   * Checks whether the given Pokémon is breed-locked by a player.
   */
  public static boolean isBreedLocked(Pokemon pokemon) {
    return pokemon.getPersistentData().getBoolean(BREED_LOCK_TAG);
  }

  // ── internal helpers ──────────────────────────────────────────────────────

  private static int lock(ServerPlayerEntity staff, Pokemon pokemon, ServerPlayerEntity owner) {
    if (isBreedLocked(pokemon)) {
      // Already locked — inform and exit
      PlayerUtils.sendMessage(
        staff != null ? staff : owner,
        PokemonUtils.replace(CobbleDaycare.language.getMessageBreedLockAlreadyLocked(), pokemon),
        CobbleDaycare.language.getPrefix(),
        TypeMessage.CHAT
      );
      return 0;
    }

    // Mark as permanently locked
    pokemon.getPersistentData().putBoolean(BREED_LOCK_TAG, true);

    // Also apply the standard breedable = false used by the rest of the mod
    CobbleDaycare.setBreedable(pokemon, false);
    pokemon.getPersistentData().putBoolean(CobbleUtilsTags.BREEDABLE_BUILDER_TAG, true);

    // Notify owner
    PlayerUtils.sendMessage(
      owner,
      PokemonUtils.replace(CobbleDaycare.language.getMessageBreedLocked(), pokemon),
      CobbleDaycare.language.getPrefix(),
      TypeMessage.CHAT
    );

    // Notify staff if different from owner
    if (staff != null && !staff.equals(owner)) {
      PlayerUtils.sendMessage(
        staff,
        PokemonUtils.replace(CobbleDaycare.language.getMessageBreedLocked(), pokemon),
        CobbleDaycare.language.getPrefix(),
        TypeMessage.CHAT
      );
    }
    return 1;
  }

  private static int unlock(ServerPlayerEntity staff, Pokemon pokemon, ServerPlayerEntity owner) {
    if (!isBreedLocked(pokemon)) {
      PlayerUtils.sendMessage(
        staff != null ? staff : owner,
        PokemonUtils.replace(CobbleDaycare.language.getMessageBreedLockNotLocked(), pokemon),
        CobbleDaycare.language.getPrefix(),
        TypeMessage.CHAT
      );
      return 0;
    }

    // Remove the permanent lock
    pokemon.getPersistentData().remove(BREED_LOCK_TAG);

    // Restore breedable state
    CobbleDaycare.setBreedable(pokemon, true);
    pokemon.getPersistentData().putBoolean(CobbleUtilsTags.BREEDABLE_BUILDER_TAG, false);

    // Notify owner
    PlayerUtils.sendMessage(
      owner,
      PokemonUtils.replace(CobbleDaycare.language.getMessageBreedUnlocked(), pokemon),
      CobbleDaycare.language.getPrefix(),
      TypeMessage.CHAT
    );

    // Notify staff if different from owner
    if (staff != null && !staff.equals(owner)) {
      PlayerUtils.sendMessage(
        staff,
        PokemonUtils.replace(CobbleDaycare.language.getMessageBreedUnlocked(), pokemon),
        CobbleDaycare.language.getPrefix(),
        TypeMessage.CHAT
      );
    }
    return 1;
  }
}
