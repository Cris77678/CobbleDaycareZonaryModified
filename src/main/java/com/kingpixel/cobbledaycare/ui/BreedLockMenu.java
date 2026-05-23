package com.kingpixel.cobbledaycare.ui;

import ca.landonjw.gooeylibs2.api.UIManager;
import ca.landonjw.gooeylibs2.api.button.GooeyButton;
import ca.landonjw.gooeylibs2.api.helpers.PaginationHelper;
import ca.landonjw.gooeylibs2.api.page.GooeyPage;
import ca.landonjw.gooeylibs2.api.page.LinkedPage;
import ca.landonjw.gooeylibs2.api.template.types.ChestTemplate;
import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.item.PokemonItem;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.kingpixel.cobbledaycare.CobbleDaycare;
import com.kingpixel.cobbledaycare.commands.base.CommandBreedLock;
import com.kingpixel.cobbleutils.Model.DurationValue;
import com.kingpixel.cobbleutils.Model.ItemModel;
import com.kingpixel.cobbleutils.Model.PanelsConfig;
import com.kingpixel.cobbleutils.Model.Rectangle;
import com.kingpixel.cobbleutils.api.PermissionApi;
import com.kingpixel.cobbleutils.util.AdventureTranslator;
import com.kingpixel.cobbleutils.util.PlayerUtils;
import com.kingpixel.cobbleutils.util.PokemonUtils;
import com.kingpixel.cobbleutils.util.TypeMessage;
import lombok.Data;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * GUI menu that lets players apply/remove breed-lock on their Pokémon.
 * Removal is only possible with the cobbledaycare.breedlock.remove permission.
 */
@Data
public class BreedLockMenu {
  private static final int POKEMONS_PER_PAGE = 45;

  private final int rows;
  private final String title;
  private final Rectangle rectangle;
  private final ItemModel previous;
  private final ItemModel close;
  private final ItemModel next;
  private final List<PanelsConfig> panels;

  // Lore shown on each Pokémon button
  private String loreLocked;
  private String loreUnlocked;
  private String loreClickToLock;
  private String loreClickToUnlock;
  private String loreNoPermissionRemove;

  transient
  private final ChestTemplate baseTemplate;

  public BreedLockMenu() {
    this.rows = 6;
    this.title = "&4🔒 Breed Lock";
    this.rectangle = new Rectangle(rows);
    this.previous = new ItemModel(45, "minecraft:arrow", "&6Previous", Collections.emptyList(), 1);
    this.close = new ItemModel(49, "minecraft:barrier", "&cClose", Collections.emptyList(), 1);
    this.next = new ItemModel(53, "minecraft:arrow", "&6Next", Collections.emptyList(), 1);
    this.panels = new ArrayList<>();
    panels.add(new PanelsConfig(new ItemModel("minecraft:red_stained_glass_pane"), rows));

    this.loreLocked = "&c🔒 BREED LOCKED";
    this.loreUnlocked = "&a🔓 Can breed";
    this.loreClickToLock = "&7Click to &cbreed-lock &7this Pokémon";
    this.loreClickToUnlock = "&7Click to &aremove &7the breed-lock";
    this.loreNoPermissionRemove = "&8You cannot remove this lock";

    ChestTemplate template = ChestTemplate.builder(rows).build();
    PanelsConfig.applyConfig(template, panels);
    rectangle.apply(template);
    this.baseTemplate = template;
  }

  /**
   * Opens the menu for the given player.
   * Shows all Pokémon from party + PC.
   */
  public void open(ServerPlayerEntity player, int position) {
    if (PlayerUtils.isCooldownMenu(player, "breedlock_menu", DurationValue.parse("1s"))) return;

    CobbleDaycare.runAsync(() -> {
      ChestTemplate template = baseTemplate.clone();

      List<GooeyButton> buttons = getButtons(player, position);

      LinkedPage.Builder builder = LinkedPage.builder()
        .title(AdventureTranslator.toNative(title));

      // Close button
      close.applyTemplate(template, close.getButton(action -> {
        // Re-open main daycare menu
        CobbleDaycare.language.getPrincipalMenu().open(player);
      }, 1, TimeUnit.SECONDS, 1));

      // Previous page
      if (position > 0) {
        previous.applyTemplate(template, previous.getButton(action -> {
          if (CobbleDaycare.config.hasOpenCooldown(action.getPlayer())) return;
          open(player, Math.max(0, position - POKEMONS_PER_PAGE));
        }, 1, TimeUnit.SECONDS, 1));
      }

      // Next page
      if (buttons.size() == POKEMONS_PER_PAGE) {
        next.applyTemplate(template, next.getButton(action -> {
          if (CobbleDaycare.config.hasOpenCooldown(action.getPlayer())) return;
          open(player, position + POKEMONS_PER_PAGE);
        }, 1, TimeUnit.SECONDS, 1));
      }

      GooeyPage page = PaginationHelper.createPagesFromPlaceholders(template, new ArrayList<>(buttons), builder);
      CobbleDaycare.server.execute(() -> UIManager.openUIForcefully(player, page));
    });
  }

  // ── private helpers ───────────────────────────────────────────────────────

  private List<GooeyButton> getButtons(ServerPlayerEntity player, int position) {
    List<GooeyButton> buttons = new ArrayList<>(POKEMONS_PER_PAGE);
    int index = 0;
    int start = position;
    int end = position + POKEMONS_PER_PAGE;

    // Party
    for (Pokemon pokemon : Cobblemon.INSTANCE.getStorage().getParty(player)) {
      if (pokemon == null) continue;
      if (pokemon.getSpecies().showdownId().equals("egg")) continue;
      if (index >= start && index < end) {
        buttons.add(buildButton(player, pokemon));
      }
      index++;
    }

    // PC
    var pcIterator = Cobblemon.INSTANCE.getStorage().getPC(player).iterator();
    while (pcIterator.hasNext()) {
      Pokemon pokemon = pcIterator.next();
      if (pokemon == null) continue;
      if (pokemon.getSpecies().showdownId().equals("egg")) continue;
      if (index >= start && index < end) {
        buttons.add(buildButton(player, pokemon));
      }
      index++;
    }

    return buttons;
  }

  private GooeyButton buildButton(ServerPlayerEntity player, Pokemon pokemon) {
    boolean locked = CommandBreedLock.isBreedLocked(pokemon);
    boolean canRemove = PermissionApi.hasPermission(player,
      List.of("cobbledaycare.admin", "cobbledaycare.breedlock.remove"), 2);

    ItemStack display = PokemonItem.from(pokemon);

    // Build lore
    List<String> lore = new ArrayList<>(PokemonUtils.replaceLore(pokemon));
    lore.add("");
    lore.add(locked ? loreLocked : loreUnlocked);
    lore.add("");
    if (locked) {
      lore.add(canRemove ? loreClickToUnlock : loreNoPermissionRemove);
    } else {
      lore.add(loreClickToLock);
    }

    // Add a red/green border item overlay tint via name prefix
    String namePrefix = locked ? "&c🔒 " : "&a🔓 ";

    return GooeyButton.builder()
      .display(display)
      .with(DataComponentTypes.CUSTOM_NAME,
        AdventureTranslator.toNative(namePrefix + PokemonUtils.getTranslatedName(pokemon)))
      .with(DataComponentTypes.LORE,
        new LoreComponent(AdventureTranslator.toNativeL(lore)))
      .onClick(action -> CobbleDaycare.runAsync(() -> {
        if (PlayerUtils.isCooldownMenu(player, "breedlock_click", DurationValue.parse("1s"))) return;

        boolean isLocked = CommandBreedLock.isBreedLocked(pokemon);

        if (isLocked) {
          // Try to remove the lock
          if (!PermissionApi.hasPermission(player,
            List.of("cobbledaycare.admin", "cobbledaycare.breedlock.remove"), 2)) {
            PlayerUtils.sendMessage(
              player,
              PokemonUtils.replace(CobbleDaycare.language.getMessageBreedLockNoPermission(), pokemon),
              CobbleDaycare.language.getPrefix(),
              TypeMessage.CHAT
            );
            // Refresh menu so they see the current state
            open(player, 0);
            return;
          }
          // Remove lock
          pokemon.getPersistentData().remove(CommandBreedLock.BREED_LOCK_TAG);
          CobbleDaycare.setBreedable(pokemon, true);
          pokemon.getPersistentData().putBoolean(
            com.kingpixel.cobbleutils.Model.CobbleUtilsTags.BREEDABLE_BUILDER_TAG, false);
          PlayerUtils.sendMessage(
            player,
            PokemonUtils.replace(CobbleDaycare.language.getMessageBreedUnlocked(), pokemon),
            CobbleDaycare.language.getPrefix(),
            TypeMessage.CHAT
          );
        } else {
          // Apply lock
          pokemon.getPersistentData().putBoolean(CommandBreedLock.BREED_LOCK_TAG, true);
          CobbleDaycare.setBreedable(pokemon, false);
          pokemon.getPersistentData().putBoolean(
            com.kingpixel.cobbleutils.Model.CobbleUtilsTags.BREEDABLE_BUILDER_TAG, true);
          PlayerUtils.sendMessage(
            player,
            PokemonUtils.replace(CobbleDaycare.language.getMessageBreedLocked(), pokemon),
            CobbleDaycare.language.getPrefix(),
            TypeMessage.CHAT
          );
        }

        // Refresh the menu to show updated state
        open(player, 0);
      }))
      .build();
  }
}
