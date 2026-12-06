package org.liquidphase.fluid;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.liquidphase.filling.Filling;

/** 黑曜石填充：单一状态，整格高度。 */
public final class ObsidianFillingFluid extends FillingFluid {

    public ObsidianFillingFluid() {
        super(Filling.OBSIDIAN);
    }

    @Override
    public Item itemForm() {
        return Items.OBSIDIAN;
    }
}