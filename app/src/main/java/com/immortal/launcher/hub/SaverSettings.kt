/*
 * Copyright (c) 2026 Starbright Lab.
 *
 * This source code is licensed under the MIT license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.immortal.launcher.hub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.immortal.launcher.LocalMedia
import com.immortal.launcher.PhotoFrameController
import com.immortal.launcher.PhotoFramePreviewActivity
import com.immortal.launcher.RemoteAlbum
import com.immortal.launcher.ScreensaverConfig
import com.immortal.launcher.ScreensaverSourcesActivity
import com.immortal.launcher.settings.SettingsDomains
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class SaverTab {
  Photos,
  Clock,
  Night,
}

enum class SaverSheet {
  Every,
  StartAfter,
  Hours,
}

/** Where someone is within the screensaver's settings. */
class SaverSettingsView(tab: SaverTab = SaverTab.Photos, sheet: SaverSheet? = null) {
  var tab by mutableStateOf(tab)
  var sheet by mutableStateOf(sheet)
}

/** Somewhere photos can come from. [id] is the source as [ScreensaverConfig] knows it. */
data class SaverAlbum(
    val id: String,
    val title: String,
    val detail: String,
    val picture: ImageBitmap?,
    val chosen: Boolean,
)

data class SaverSettingsState(
    val light: Boolean,
    val settings: ScreensaverConfig.Settings,
    val albums: List<SaverAlbum> = emptyList(),
    /** Seconds untouched before the photos come on, when the Portal says. */
    val startAfter: Int? = null,
    val hidden: Int = 0,
    /** Whether Android lets us change when they start. */
    val mayChangeStart: Boolean = true,
)

class SaverSettingsActions(
    val onBack: () -> Unit = {},
    val onHome: () -> Unit = {},
    val onTry: () -> Unit = {},
    val onAlbum: (SaverAlbum) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onHidden: () -> Unit = {},
    val onMore: () -> Unit = {},
    val onStartAfter: (Int) -> Unit = {},
    val onAllow: () -> Unit = {},
    /** Keeps any number of settings, by their keys in [SettingsDomains.screensaver]. */
    val onSet: (Map<String, Any>) -> Unit = {},
)

/** What the hub's own screensaver page has already, so that "More options" need not repeat it. */
internal val SAVER_HAS =
    setOf(
        "clockFace", "photoSource", "fit", "cropVertical", "blurBackground", "intervalSec",
        "showNowPlaying", "showGradient", "overnightEnabled", "overnightStartMin", "overnightEndMin",
        "overnightNightClock", "hubFace", "showWeather", "nightWhenDark", "nightBrightness")

private val EVERY = listOf(10, 30, 60, 120, 300, 600)
private val START = listOf(60, 120, 300, 600, 1800)

internal fun span(seconds: Int): String =
    when {
      seconds < 60 -> "$seconds seconds"
      seconds == 60 -> "1 minute"
      seconds % 60 == 0 -> "${seconds / 60} minutes"
      else -> "${seconds / 60} min ${seconds % 60} sec"
    }

/** Photos, clock and night. Stateless apart from [view]. */
@Composable
fun SaverSettingsScreen(
    state: SaverSettingsState,
    actions: SaverSettingsActions,
    view: SaverSettingsView = remember { SaverSettingsView() },
) {
  val close = { view.sheet = null }
  SettingsPage(
      state.light,
      "Screensaver",
      actions.onBack,
      actions.onHome,
      view.sheet?.let { sheetFor(it, state, actions, close) },
      close,
      button = { Pill("Try it", HubIcon.Play, "Try the screensaver", onPress = actions.onTry) },
      tabs = { wide ->
        Tabs(SaverTab.entries.map { it.name }, view.tab.name, if (wide) 56.dp else 52.dp) {
          view.tab = SaverTab.valueOf(it)
        }
      }) { wide ->
        Swap(view.tab, { it }) { tab ->
          Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            when (tab) {
              SaverTab.Photos -> Photos(state, actions, view, wide)
              SaverTab.Clock -> Clocks(state, actions, wide)
              SaverTab.Night -> Night(state, actions, view, wide)
            }
          }
        }
      }
}

@Composable
private fun Photos(s: SaverSettingsState, a: SaverSettingsActions, view: SaverSettingsView, wide: Boolean) {
  val whole = s.settings.fit == ScreensaverConfig.FIT_FIT
  val albums: List<@Composable () -> Unit> =
      s.albums.map { album ->
        {
          Card(album.title, album.detail, album.chosen, { a.onAlbum(album) }) {
            if (album.picture != null)
                Image(album.picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else HubGlyph(HubIcon.Photo, 63.dp, 1.4f, LocalHubColours.current.inkMuted)
          }
        }
      }
  val add: @Composable () -> Unit = {
    Card("Add photos", "From your phone or a folder", null, a.onAdd) {
      HubGlyph(HubIcon.Plus, 63.dp, 1.4f, LocalHubColours.current.ink)
    }
  }
  Cards(wide, albums + add)
  Column {
    Rows(
        wide,
        listOfNotNull(
            { ValueRow("Change photo every", span(s.settings.intervalSec), HubIcon.Timer) { view.sheet = SaverSheet.Every } },
            {
              Choice("Show whole photos", HubIcon.Frame, whole, "Nothing cut off, with a plain mount") {
                a.onSet(
                    mapOf(
                        "fit" to if (whole) ScreensaverConfig.FIT_FILL else ScreensaverConfig.FIT_FIT,
                        "blurBackground" to whole))
              }
            },
            s.startAfter?.let {
              { ValueRow("Start after", span(it), HubIcon.Clock) { view.sheet = SaverSheet.StartAfter } }
            },
            {
              ValueRow(
                  "Hidden photos",
                  when (s.hidden) {
                    0 -> "None"
                    1 -> "1 photo"
                    else -> "${s.hidden} photos"
                  },
                  HubIcon.Hide,
                  a.onHidden)
            },
            { ValueRow("More options", "Sound, calendar, power and more", HubIcon.Sliders, a.onMore) }))
  }
}

@Composable
private fun Clocks(s: SaverSettingsState, a: SaverSettingsActions, wide: Boolean) {
  val picture = s.albums.firstOrNull { it.chosen && it.picture != null } ?: s.albums.firstOrNull { it.picture != null }
  val sample =
      remember(s.light) {
        SaverLook(ClockText("10", "24", "Thursday", "17 December"), s.light, HubWeather(9, 11, 6, 2, true, 480, 960, 0))
      }
  Cards(
      wide,
      SaverFace.entries.map { face ->
        {
          Card(face.title, null, face == SaverFace.byId(s.settings.hubFace), { a.onSet(mapOf("hubFace" to face.id)) }) {
            picture?.picture?.let {
              Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            // The real thing, made small.
            Miniature { SaverScreen(sample.copy(face = face, weather = sample.weather.takeIf { s.settings.showWeather })) }
          }
        }
      })
  Column {
    Rows(
        wide,
        listOf(
            {
              Choice("Weather", HubIcon.Rain, s.settings.showWeather) {
                a.onSet(mapOf("showWeather" to !s.settings.showWeather))
              }
            },
            {
              Choice("What’s playing", HubIcon.Speaker, s.settings.showNowPlaying) {
                a.onSet(mapOf("showNowPlaying" to !s.settings.showNowPlaying))
              }
            }))
  }
}

@Composable
private fun Night(s: SaverSettingsState, a: SaverSettingsActions, view: SaverSettingsView, wide: Boolean) {
  val set = s.settings
  val on = set.overnightEnabled && set.overnightNightClock
  Column {
    Rows(
        wide,
        listOf(
            {
              Choice("Night clock", HubIcon.Moon, on, "A dim red clock on black, nothing else") {
                a.onSet(mapOf("overnightNightClock" to !on, "overnightEnabled" to !on))
              }
            },
            {
              ValueRow(
                  "Hours",
                  "${clockTime(set.overnightStartMin)} to ${clockTime(set.overnightEndMin)}",
                  HubIcon.Clock) {
                    view.sheet = SaverSheet.Hours
                  }
            },
            {
              Choice("When the room is dark", HubIcon.Brightness, set.nightWhenDark, "Even outside these hours") {
                a.onSet(mapOf("nightWhenDark" to !set.nightWhenDark))
              }
            }))
  }
  Box(Modifier.fillMaxWidth(if (wide) 0.477f else 1f).padding(top = 20.dp)) {
    Slider("Night brightness", HubIcon.Moon, set.nightBrightness) { a.onSet(mapOf("nightBrightness" to it)) }
  }
}

private fun sheetFor(
    sheet: SaverSheet,
    s: SaverSettingsState,
    a: SaverSettingsActions,
    close: () -> Unit,
): SettingsSheet =
    when (sheet) {
      SaverSheet.Every ->
          SettingsSheet("every", "Change photo every") {
            Column {
              EVERY.forEach {
                Pick(span(it), it == s.settings.intervalSec) {
                  close()
                  a.onSet(mapOf("intervalSec" to it))
                }
              }
            }
          }
      SaverSheet.StartAfter ->
          SettingsSheet("start", "Start after") {
            if (!s.mayChangeStart) {
              Words(
                  "This is the Portal’s own setting. Android needs your say-so once before it can be changed from here.",
                  24,
                  LocalHubColours.current.inkMuted)
              Pill("Allow", HubIcon.Check, style = PillStyle.Primary) {
                close()
                a.onAllow()
              }
            } else {
              Column {
                START.forEach {
                  Pick(span(it), it == s.startAfter) {
                    close()
                    a.onStartAfter(it)
                  }
                }
              }
            }
          }
      SaverSheet.Hours ->
          SettingsSheet("hours", "Hours") {
            val from = s.settings.overnightStartMin
            val until = s.settings.overnightEndMin
            fun move(key: String, at: Int, by: Int) =
                a.onSet(mapOf(key to Math.floorMod(at + by, 24 * 60)))
            Label("From", 26, 1.2f, FontWeight.Medium)
            Steps(
                clockTime(from),
                "Start earlier",
                "Start later",
                { move("overnightStartMin", from, -15) },
                { move("overnightStartMin", from, 15) })
            Label("Until", 26, 1.2f, FontWeight.Medium)
            Steps(
                clockTime(until),
                "End earlier",
                "End later",
                { move("overnightEndMin", until, -15) },
                { move("overnightEndMin", until, 15) })
          }
    }

// --- cards -----------------------------------------------------------------------

@Composable
private fun Cards(wide: Boolean, cards: List<@Composable () -> Unit>) {
  val columns = if (wide) 4 else 2
  Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(28.dp)) {
    cards.chunked(columns).forEach { row ->
      Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        row.forEach { Box(Modifier.weight(1f)) { it() } }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

/** A picture to choose by. [chosen] is null for one that only leads somewhere. */
@Composable
private fun Card(
    title: String,
    detail: String?,
    chosen: Boolean?,
    onPress: () -> Unit,
    picture: @Composable () -> Unit,
) {
  val c = LocalHubColours.current
  Column(
      Modifier.press(RoundedCornerShape(24.dp), if (chosen == null) Role.Button else Role.RadioButton, onPress = onPress)
          .semantics(mergeDescendants = true) { if (chosen != null) selected = chosen },
      verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(1.6f)
                .border(5.dp, if (chosen == true) c.ink else Color.Transparent, RoundedCornerShape(24.dp))
                .padding(if (chosen == true) 9.dp else 0.dp)
                .clip(RoundedCornerShape(if (chosen == true) 16.dp else 20.dp))
                .background(c.control),
            Alignment.Center) {
              picture()
              if (chosen == true) Tick(HubIcon.Check, Modifier.align(Alignment.TopEnd))
            }
        Column {
          Label(title, 26, 1.25f, FontWeight.Medium, clip = true)
          detail?.let { Label(it, 22, 1.3f, colour = c.inkMuted, clip = true) }
        }
      }
}

@Composable
private fun Tick(icon: HubIcon, modifier: Modifier) {
  val c = LocalHubColours.current
  Box(
      modifier.padding(12.dp).size(44.dp).background(c.surfaceRaised, CircleShape),
      contentAlignment = Alignment.Center) {
        HubGlyph(icon, 28.dp, 2.2f, c.ink)
      }
}

/** Lays [content] out at the size of a whole screen, then shrinks it to fit. Only to be looked at. */
@Composable
private fun Miniature(content: @Composable () -> Unit) {
  Box(
      Modifier.clearAndSetSemantics {}.layout { measurable, constraints ->
        val scale = constraints.maxWidth / SCREEN_WIDE
        val whole =
            measurable.measure(
                Constraints.fixed(SCREEN_WIDE.toInt(), (constraints.maxHeight / scale).toInt()))
        layout(constraints.maxWidth, constraints.maxHeight) {
          whole.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
          }
        }
      }) {
        content()
      }
}

private const val SCREEN_WIDE = 1280f

// --- hidden photos ---------------------------------------------------------------

@Composable
internal fun HiddenPhotosScreen(
    light: Boolean,
    /** Null until they have been read. */
    photos: List<HiddenPhoto>?,
    hidden: Set<String>,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onHide: (HiddenPhoto, Boolean) -> Unit,
) {
  SettingsPage(light, "Hidden photos", onBack, onHome) { wide ->
    val c = LocalHubColours.current
    if (photos == null) return@SettingsPage
    Words(
        if (photos.isEmpty()) "No photos are hidden. To hide one, tap the photo frame while it is showing."
        else "Tap one to put it back on the photo frame.",
        24,
        c.inkMuted)
    Spacer(Modifier.height(24.dp))
    Cards(
        wide,
        photos.mapIndexed { i, photo ->
          {
            val away = photo.look in hidden
            Box(
                Modifier.fillMaxWidth()
                    .aspectRatio(1.6f)
                    .press { onHide(photo, !away) }
                    .semantics {
                      contentDescription = "Hidden photo ${i + 1}"
                      stateDescription = if (away) "Hidden" else "Back on the photo frame"
                    }
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.control),
                Alignment.Center) {
                  Box(Modifier.fillMaxSize().alpha(if (away) 0.45f else 1f), Alignment.Center) {
                    val picture = remember(photo) { photo.picture?.asImageBitmap() }
                    if (picture != null)
                        Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else HubGlyph(HubIcon.Photo, 63.dp, 1.4f, c.inkMuted)
                  }
                  Tick(if (away) HubIcon.Hide else HubIcon.Check, Modifier.align(Alignment.TopEnd))
                }
          }
        })
  }
}

// --- the Portal's side -----------------------------------------------------------

@Composable
internal fun SaverSettings(
    light: Boolean,
    view: SaverSettingsView,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onHidden: () -> Unit,
    onMore: () -> Unit,
) {
  val context = LocalContext.current
  var looks by remember { mutableStateOf(0) }
  WhenBack { looks++ }
  val settings = remember(looks) { ScreensaverConfig.load(context) }
  val pictures by
      produceState(emptyMap<String, ImageBitmap?>(), settings.folderPath) {
        value =
            withContext(Dispatchers.IO) {
              mapOf(
                  ScreensaverConfig.SOURCE_DEFAULT to scenery(context),
                  ScreensaverConfig.SOURCE_FOLDER to settings.folderPath?.let(::firstOf))
            }
      }
  fun set(changes: Map<String, Any>) {
    SettingsDomains.screensaver.apply(context, JSONObject(changes))
    looks++
  }
  SaverSettingsScreen(
      SaverSettingsState(
          light,
          settings,
          albumsOf(settings).map { it.copy(picture = pictures[it.id]) },
          remember(looks) { startAfter(context) },
          remember(looks) { HiddenPhotos(context).count },
          remember(looks) { Settings.System.canWrite(context) }),
      SaverSettingsActions(
          onBack = onBack,
          onHome = onHome,
          onTry = {
            context.startActivity(
                Intent(context, PhotoFramePreviewActivity::class.java)
                    .putExtra(PhotoFramePreviewActivity.EXTRA_NIGHT, view.tab == SaverTab.Night))
          },
          onAlbum = {
            when {
              it.id == WINTER -> ScreensaverConfig.setFeed(context, ScreensaverConfig.FEED_WINTER)
              it.id == ScreensaverConfig.SOURCE_DEFAULT && settings.feed == ScreensaverConfig.FEED_WINTER ->
                  ScreensaverConfig.setFeed(context, ScreensaverConfig.FEED_PICSUM)
              else -> ScreensaverConfig.setSource(context, it.id)
            }
            looks++
          },
          onAdd = { context.startActivity(Intent(context, ScreensaverSourcesActivity::class.java)) },
          onHidden = onHidden,
          onMore = onMore,
          onStartAfter = {
            runCatching {
              Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, it * 1000)
            }
            looks++
          },
          onAllow = {
            runCatching {
              context.startActivity(
                  Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
            }
          },
          onSet = ::set),
      view)
}

private fun startAfter(context: Context): Int? =
    Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 0)
        .takeIf { it > 0 }
        ?.div(1000)

/** The album that is the online winter feed rather than a source of its own. */
private const val WINTER = "winter"

/** Each place photos have been set up to come from, the chosen one or not, and then the scenery. */
internal fun albumsOf(s: ScreensaverConfig.Settings): List<SaverAlbum> {
  fun album(id: String, setUp: Boolean, inUse: Boolean, title: String, detail: String) =
      if (setUp) SaverAlbum(id, title, detail, null, inUse) else null
  val others =
      listOfNotNull(
          album(
              ScreensaverConfig.SOURCE_FOLDER,
              !s.folderPath.isNullOrBlank(),
              s.usesFolder,
              LocalMedia.displayName(s.folderPath.orEmpty()),
              "A folder on this Portal"),
          album(
              ScreensaverConfig.SOURCE_URL,
              !s.albumUrl.isNullOrBlank(),
              s.usesUrl,
              "Shared album",
              RemoteAlbum.providerName(s.albumUrl.orEmpty())),
          album(
              ScreensaverConfig.SOURCE_IMMICH,
              !s.immichUrl.isNullOrBlank() && !s.immichKey.isNullOrBlank(),
              s.usesImmich,
              s.immichAlbumName?.takeIf { it.isNotBlank() } ?: "All photos",
              "Immich"),
          album(
              ScreensaverConfig.SOURCE_SMB,
              !s.smbHost.isNullOrBlank() && !s.smbShare.isNullOrBlank(),
              s.usesSmb,
              s.smbPath.orEmpty().trim('/').substringAfterLast('/').ifBlank { s.smbShare.orEmpty() },
              "Network share"),
          album(
              ScreensaverConfig.SOURCE_DAV,
              !s.davUrl.isNullOrBlank(),
              s.usesDav,
              Uri.decode(s.davUrl.orEmpty().trimEnd('/').substringAfterLast('/')),
              "WebDAV"),
          album(
              ScreensaverConfig.SOURCE_WEBURL,
              !s.webUrl.isNullOrBlank(),
              s.usesWebUrl,
              "Web page",
              Uri.parse(s.webUrl.orEmpty()).host.orEmpty()))
  val online = others.none { it.chosen }
  val winter = s.feed == ScreensaverConfig.FEED_WINTER
  return others +
      SaverAlbum(ScreensaverConfig.SOURCE_DEFAULT, "Scenery", "A new photo each time", null, online && !winter) +
      SaverAlbum(WINTER, "Winter", "Snow, frost and Christmas", null, online && winter)
}

private fun scenery(context: Context): ImageBitmap? =
    runCatching {
          val folder = PhotoFrameController.FALLBACK_DIR
          val name = context.assets.list(folder)!!.filter { it.endsWith(".jpg") }.min()
          small { options -> context.assets.open("$folder/$name").use { BitmapFactory.decodeStream(it, null, options) } }
        }
        .getOrNull()

private fun firstOf(folder: String): ImageBitmap? =
    runCatching {
          val first = LocalMedia.enumerate(folder, includeVideo = false, max = 1).first().path
          small { BitmapFactory.decodeFile(File(first).path, it) }
        }
        .getOrNull()

/** Decodes at no more than it takes for a card. */
private fun small(decode: (BitmapFactory.Options) -> Bitmap?): ImageBitmap? {
  val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  decode(options)
  options.inSampleSize = (minOf(options.outWidth, options.outHeight) / 350).coerceAtLeast(1).takeHighestOneBit()
  options.inJustDecodeBounds = false
  return decode(options)?.asImageBitmap()
}

@Composable
internal fun HiddenPage(light: Boolean, onBack: () -> Unit, onHome: () -> Unit) {
  val context = LocalContext.current
  val store = remember { HiddenPhotos(context) }
  var back by remember { mutableStateOf(emptySet<String>()) }
  val photos by
      produceState<List<HiddenPhoto>?>(null) { value = withContext(Dispatchers.IO) { store.all() } }
  HiddenPhotosScreen(
      light, photos, photos.orEmpty().map { it.look }.toSet() - back, onBack, onHome) { photo, hide ->
        store.set(photo, hide)
        back = if (hide) back - photo.look else back + photo.look
      }
}
