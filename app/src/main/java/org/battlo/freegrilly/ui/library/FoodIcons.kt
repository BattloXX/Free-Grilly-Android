package org.battlo.freegrilly.ui.library

import androidx.annotation.DrawableRes
import org.battlo.freegrilly.R

/**
 * Icon of a food. The emoji stored with the food depends on the phone's font, so the library draws
 * its own: by food where the cut is recognisable, otherwise by category.
 */
@DrawableRes
internal fun foodIcon(id: String, category: String): Int = when {
    category == "custom" -> R.drawable.ic_tools_kitchen_2
    id.endsWith("_burger") || id == "pork_meatballs" -> R.drawable.ic_burger
    id == "pork_brats" -> R.drawable.ic_sausage
    id == "pork_shoulder" || id == "lamb_leg" || id == "lamb_shank" -> R.drawable.ic_meat
    id.startsWith("duck_") -> R.drawable.ic_duck
    else -> foodCategoryIcon(category)
}

@DrawableRes
internal fun foodCategoryIcon(category: String): Int = when (category) {
    "beef" -> R.drawable.ic_steak
    "pork" -> R.drawable.ic_pig
    "poultry" -> R.drawable.ic_drumstick
    "fish" -> R.drawable.ic_fish
    "lamb" -> R.drawable.ic_meat
    "game" -> R.drawable.ic_deer
    else -> R.drawable.ic_tools_kitchen_2
}
