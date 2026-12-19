package io.composecast.android

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.graphics.vector.ImageVector
import io.composecast.protocol.ChromeIcons

/**
 * The vectors of the icon names a server may use in a screen's toolbar and the bottom navigation
 * (T-086, ADR 0061; the catalog is [ChromeIcons]): Material icons, bundled, nothing is downloaded.
 */
public object ComposeCastIcons {
    private val vectors: Map<String, ImageVector> by lazy {
        mapOf(
            "account_box" to Icons.Filled.AccountBox,
            "account_circle" to Icons.Filled.AccountCircle,
            "add" to Icons.Filled.Add,
            "add_circle" to Icons.Filled.AddCircle,
            "arrow_back" to Icons.AutoMirrored.Filled.ArrowBack,
            "arrow_forward" to Icons.AutoMirrored.Filled.ArrowForward,
            "build" to Icons.Filled.Build,
            "call" to Icons.Filled.Call,
            "check" to Icons.Filled.Check,
            "check_circle" to Icons.Filled.CheckCircle,
            "close" to Icons.Filled.Close,
            "date_range" to Icons.Filled.DateRange,
            "delete" to Icons.Filled.Delete,
            "done" to Icons.Filled.Done,
            "edit" to Icons.Filled.Edit,
            "email" to Icons.Filled.Email,
            "exit_to_app" to Icons.AutoMirrored.Filled.ExitToApp,
            "face" to Icons.Filled.Face,
            "favorite" to Icons.Filled.Favorite,
            "favorite_border" to Icons.Filled.FavoriteBorder,
            "home" to Icons.Filled.Home,
            "info" to Icons.Filled.Info,
            "list" to Icons.AutoMirrored.Filled.List,
            "location_on" to Icons.Filled.LocationOn,
            "lock" to Icons.Filled.Lock,
            "mail_outline" to Icons.Filled.MailOutline,
            "menu" to Icons.Filled.Menu,
            "more_vert" to Icons.Filled.MoreVert,
            "notifications" to Icons.Filled.Notifications,
            "person" to Icons.Filled.Person,
            "phone" to Icons.Filled.Phone,
            "place" to Icons.Filled.Place,
            "play_arrow" to Icons.Filled.PlayArrow,
            "refresh" to Icons.Filled.Refresh,
            "search" to Icons.Filled.Search,
            "send" to Icons.AutoMirrored.Filled.Send,
            "settings" to Icons.Filled.Settings,
            "share" to Icons.Filled.Share,
            "shopping_cart" to Icons.Filled.ShoppingCart,
            "star" to Icons.Filled.Star,
            "thumb_up" to Icons.Filled.ThumbUp,
            "warning" to Icons.Filled.Warning,
        )
    }

    /** The vector of [name]; `null` for a name this SDK does not know (a newer server): show the label. */
    public fun vector(name: String): ImageVector? = vectors[name]

    /** Every name [vector] knows; equals [ChromeIcons.NAMES] (tested). */
    public val names: Set<String> get() = vectors.keys
}
