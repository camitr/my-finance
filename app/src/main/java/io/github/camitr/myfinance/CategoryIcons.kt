package io.github.camitr.myfinance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** An icon a category can have. [tint] picks one of the theme's chart colours. [words] are the starts of matching words. */
class CategoryIcon(val key: String, private val tint: Int, words: String, path: String) {
    val image: ImageVector = Icons.icon(key, path)
    private val starts = words.split(" ").filter { it.isNotEmpty() }
    val color: Color get() = Palette.icon(tint)

    fun matches(word: String) = starts.any { if (it.length <= 3) word == it else word.startsWith(it) }
}

val CATEGORY_ICONS = listOf(
    CategoryIcon("Vegetables", 2, "vegi vegg vege sabzi sabji salad", "M14 9C18 13 9 20 4 20C4 15 11 6 15 10M14 9L19 4M14 9L20 9M14 9L15 4"),
    CategoryIcon("Fruit", 1, "fruit apple mango", "M12 8C8 5 4 8 5 13C6 18 9 21 12 19C15 21 18 18 19 13C20 8 16 5 12 8ZM12 8C12 5 13 4 15 3"),
    CategoryIcon("Dairy", 0, "dairy milk curd paneer egg eggs butter", "M8 3H16M9 3V7L7 11V21H17V11L15 7V3M7 14H17"),
    CategoryIcon("Cart", 2, "groc kirana supermarket mart dmart bazar aata atta rice shop shoping shopp amazon flipkart", "M3 4H5L7.2 15H17.5L19.5 7H6.2M9 19.5H9.1M16.5 19.5H16.6"),
    CategoryIcon("Food", 1, "food eating dinner lunch breakfast restaurant kitchen cook meal snack zomato swiggy", "M7 3V10A2 2 0 0 0 11 10V3M9 12V21M16 3C14 5 14 10 16 12V21"),
    CategoryIcon("Drinks", 3, "beverage drink coffee tea juice chai", "M5 8H16V15A4 4 0 0 1 12 19H9A4 4 0 0 1 5 15ZM16 10H18A2 2 0 0 1 18 14H16M9 3V5M12 3V5"),
    CategoryIcon("Sweets", 4, "sweet chocolate cake bread bakery icecream dessert", "M5 12H19V20H5ZM5 15C8 18 9 13 12 15C15 18 16 13 19 15M12 12V7M12 4V4.1"),
    CategoryIcon("Car", 3, "taxi car cab auto uber parking transport", "M4 16V12L6 7H18L20 12V16ZM4 12H20M7.5 16V18.5M16.5 16V18.5"),
    CategoryIcon("Train", 0, "train metro bus rail", "M6 4H18V16H6ZM6 11H18M9 13.5H9.1M15 13.5H15.1M8 16L6 20M16 16L18 20"),
    CategoryIcon("Bike", 2, "bike cycle bicycle scooter activa", "M2.5 16A3.5 3.5 0 1 0 9.5 16A3.5 3.5 0 1 0 2.5 16M14.5 16A3.5 3.5 0 1 0 21.5 16A3.5 3.5 0 1 0 14.5 16M6 16L10 9H15L18 16M10 9L12 16M14 6H16"),
    CategoryIcon("Fuel", 1, "petrol diesel fuel cng", "M5 20V4H14V20M3 20H16M5 10H14M14 12H17V17A1.5 1.5 0 0 0 20 17V8L17 5"),
    CategoryIcon("Travel", 0, "holiday trip travel flight tour vacation", "M3 13L21 4L15 20L11 14ZM11 14L21 4"),
    CategoryIcon("Bed", 4, "hotel stay bedroom bed", "M3 6V19M3 16H21V19M21 16V12A2 2 0 0 0 19 10H10V16M5 12.5H7"),
    CategoryIcon("Home", 0, "rent home house household room", "M4 11L12 4L20 11V20H4ZM10 20V14H14V20"),
    CategoryIcon("Furniture", 3, "furnit sofa decor", "M6 12V7H18V12M4 11H6V15H18V11H20V18H4ZM6 18V20M18 18V20"),
    CategoryIcon("Appliances", 2, "appliance machine washing laundry", "M5 3H19V21H5ZM8 13A4 4 0 1 0 16 13A4 4 0 1 0 8 13M8 6H8.1M11 6H11.1"),
    CategoryIcon("Cleaning", 2, "clean toilet soap bath maid", "M12 3C9 8 6 11 6 15A6 6 0 0 0 18 15C18 11 15 8 12 3Z"),
    CategoryIcon("Repair", 3, "repair service maintenance tool", "M14 6A4 4 0 0 1 19 4L16.5 6.5L17.5 7.5L20 5A4 4 0 0 1 15 11L8 20L4 16L13 9A4 4 0 0 1 14 6Z"),
    CategoryIcon("Electricity", 3, "electric power bill light", "M13 3L5 14H11L10 21L18 10H12Z"),
    CategoryIcon("Gas", 1, "gas lpg cylinder", "M12 3C13 8 18 10 18 15A6 6 0 0 1 6 15C6 12 8 11 9 9C10 11 11 11 11.5 10C12 8 11 5 12 3Z"),
    CategoryIcon("Phone", 0, "mobile phone recharge", "M7 3H17V21H7ZM11 18H13"),
    CategoryIcon("Internet", 0, "wifi internet broadband", "M3 9C8 4 16 4 21 9M6 12.5C9.5 9 14.5 9 18 12.5M9 16C11 14 13 14 15 16M12 19.5H12.1"),
    CategoryIcon("Screen", 4, "tv ott netflix subscription software computer ai app", "M3 5H21V16H3ZM8 20H16M12 16V20"),
    CategoryIcon("Health", 4, "health hospital doctor medical fitness gym insurance", "M12 20S4 15 4 9A4 4 0 0 1 12 8A4 4 0 0 1 20 9C20 15 12 20 12 20Z"),
    CategoryIcon("Medicine", 2, "medicine pharmacy tablet pill", "M5 13L13 5A4.2 4.2 0 0 1 19 11L11 19A4.2 4.2 0 0 1 5 13ZM9 9L15 15"),
    CategoryIcon("Education", 0, "educat school tuition tution academy college course exam", "M2 9L12 4L22 9L12 14ZM6 11V16C9 19 15 19 18 16V11M22 9V15"),
    CategoryIcon("Book", 3, "book textbook stationery", "M5 4H17A2 2 0 0 1 19 6V20H7A2 2 0 0 1 5 18ZM5 18A2 2 0 0 1 7 16H19"),
    CategoryIcon("Music", 4, "music song concert", "M9 18V6L19 4V16M4 18A2.5 2.5 0 1 0 9 18A2.5 2.5 0 1 0 4 18M14 16A2.5 2.5 0 1 0 19 16A2.5 2.5 0 1 0 14 16"),
    CategoryIcon("Fun", 1, "fun toy game entertain movie cinema sport play", "M4 7H20V17H4ZM4 10H20M8 7L6 10M13 7L11 10M18 7L16 10"),
    CategoryIcon("Gift", 4, "gift birthday bday celebrat donation charity", "M4 9H20V13H4ZM6 13V20H18V13M12 9V20M12 9C8 9 7 4 10 4C12 4 12 9 12 9C12 9 12 4 14 4C17 4 16 9 12 9"),
    CategoryIcon("Festival", 1, "festival pooja puja flower temple diwali", "M10 12A2 2 0 1 0 14 12A2 2 0 1 0 10 12M12 10C9 6 10 3 12 3S15 6 12 10M12 14C9 18 10 21 12 21S15 18 12 14M10 12C6 15 3 14 3 12S6 9 10 12M14 12C18 9 21 10 21 12S18 15 14 12"),
    CategoryIcon("Clothes", 0, "apparel cloth fashion dress shirt", "M9 4L3 7L5 11L7 10V20H17V10L19 11L21 7L15 4A3 3 0 0 1 9 4Z"),
    CategoryIcon("Shoes", 3, "shoe footwear", "M3 7V17H21V14C18 13 15 12 12 7L9 9ZM3 14H21"),
    CategoryIcon("Beauty", 4, "beauty makeup cosmetic salon hair parlour accessor jewel", "M12 3L14 10L21 12L14 14L12 21L10 14L3 12L10 10Z"),
    CategoryIcon("Loan", 1, "emi loan mortgage credit bank", "M3 9L12 4L21 9ZM5 9V17M10 9V17M14 9V17M19 9V17M3 20H21"),
    CategoryIcon("Tax", 3, "tax fee fine", "M6 3H18V21L15 19L12 21L9 19L6 21ZM9 8H15M9 12H15"),
    CategoryIcon("Income", 0, "salary bonus income allowance wage petty interest refund cashback cash atm", "M4 7H20V19H4ZM4 7L15 4V7M15 13H20"),
    CategoryIcon("Savings", 2, "saving invest ssy mutual fund stock gold deposit sip ppf", "M4 18L10 12L13 15L20 7M15 7H20V12"),
    CategoryIcon("Person", 4, "person family kid child baby pet", "M8 8A4 4 0 1 0 16 8A4 4 0 1 0 8 8M4 20C5 15 19 15 20 20"),
    CategoryIcon("Tag", 0, "", "M4 4H12L20 12L12 20L4 12ZM8 8H8.1"),
)

private val DEFAULT = CATEGORY_ICONS.last()
private val TRANSFER = CategoryIcon("Transfer", -1, "", "M4 8H19L15 4M20 16H5L9 20")

fun words(name: String) = name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

/** The first icon that fits a word of the name, or null. */
fun guessIcon(name: String): CategoryIcon? = words(name).firstNotNullOfOrNull { word -> CATEGORY_ICONS.firstOrNull { it.matches(word) } }

/** The chosen icon, else one that fits the name, else the parent category's. */
fun Snapshot.icon(c: Category?): CategoryIcon {
    if (c == null) return DEFAULT
    return CATEGORY_ICONS.firstOrNull { it.key == c.icon } ?: guessIcon(c.name)
        ?: category(c.parentId)?.let(::icon) ?: if (c.kind == Kind.INCOME) CATEGORY_ICONS.first { it.key == "Income" } else DEFAULT
}

fun Snapshot.icon(t: Tx) = if (t.kind == Kind.TRANSFER) TRANSFER else icon(category(t.categoryId))

@Composable
fun IconTile(icon: CategoryIcon, size: Dp = 38.dp) = Box(
    Modifier.size(size).background(icon.color.copy(alpha = 0.18f), RoundedCornerShape(12.dp)), Alignment.Center,
) { Icon(icon.image, null, Modifier.size(size * 0.56f), icon.color) }
