# Zune HD 4.5.114 firmware assets

Inventory of user-supplied assets inside the final Zune HD firmware package (`PavoBaseline.cab`, version `4.5.114`), split by whether they scale cleanly from the Zune HD's `272×480` canvas to modern high-DPI Android displays (`1080p`/`1440p`).

Nothing from Microsoft is bundled in this repository or APK. All extracted assets are read locally on the phone from the user's own `PavoBaseline.cab` (or `EXT.bin`), verified by SHA-256, and kept in app-private no-backup storage.

## Container SHA-256 hashes (`4.5.114`)

| File | Location | Size | SHA-256 |
|---|---|---|---|
| `PavoBaseline.cab` | Top-level CAB (LZX:16) | 28,384,856 B | `f674a79af0db514aa934e4a630ee385f0445f9fab33bfe632da328fe55fd1702` |
| `EXT.bin` | Inside CAB (WinCE `B000FF`) | 39,366,567 B | `c2255daab91fbf013a0dd615da6ebb52865de511910e57a1700514b123821b63` |
| `NK.bin` | Inside CAB (WinCE `B000FF`) | 12,004,095 B | `43b4efcc5718e123d929873f3951e6500564c0733e422d8ec7bfad4d39dc2963` |
| `PavoBaseline.cab` (`4.5.109`) | Earlier 4.5 CAB (also recognized) | — | `d6f7f7587845a321f86d1c7df641fb020201c7788666b05d7f74af8c69420cb1` |

## Assets that scale well (extracted and used directly)

### 1. TrueType UI fonts (`EXT.bin`)

Vector outlines scale cleanly to any screen density. All six weights map one-to-one onto `FaceSlot`, including a dedicated Black weight so `FontWeight.Black` draws directly without synthetic bold stroking.

| Slot | ROM File | Size | SHA-256 |
|---|---|---|---|
| Light | `ZegoeUI_L.ttf` | 34,148 B | `a216022d5a70fbe347c04b1d5632fa85233e2acbb1f21fc1126519aeee1c6a7f` |
| SemiLight | `ZegoeUI_SL.ttf` | 34,768 B | `e3b170f9031d8a1341542e85d5750b7c5f4614df6a2992843b7b8f7692f2b415` |
| Regular | `ZegoeUI.ttf` | 31,884 B | `6a734695a90df66872a87bbfa79282e7743d6492994be11cba78dcd006634e9c` |
| SemiBold | `ZegoeUI_SB.ttf` | 46,252 B | `848335ad57e411d47a158f4951c969e274dd492b1d51bb741a7eb6431a18a166` |
| Bold | `ZegoeUI_B.ttf` | 31,876 B | `5457469876cdef7c00135030963adbdc12e64b89f5a255dd5260d44e36fe21d0` |
| Black | `ZegoeUI_Blk.ttf` | 45,604 B | `bf8fce3dad05c6cf3ceefaebddfcb45f05cc19daf93f16a5c04d08cb0a0bf094` |

### 2. TrueType CJK fallback fonts (`EXT.bin`)

Chained behind every Zegoe UI face via `Typeface.CustomFallbackBuilder` (Android 10+) so Japanese and Korean titles render in the firmware's matching fallback typefaces.

| Script | ROM File | Size | SHA-256 |
|---|---|---|---|
| Japanese | `MeiryoForZune.ttf` | 9,860,088 B | `31eaa6728655ba4889c0ff4abcc7b77bb6bb9006f6c37ac6721f857ec821c131` |
| Korean | `MalgunForZune.ttf` | 2,314,428 B | `999b98ccb5ddf8f0f881de156a242e9363ce82eeac86465d499709b4c2cbf01c` |

### 3. Soft feathered glow textures (`NK.bin → skin_default.gem`)

Pure white-on-transparent alpha gradients with no sharp edges; bilinear upscaling stays smooth at any DPI and tints via `BlendMode.SrcIn` (`timelineGlow.png` and album-cover `star.png` light up on dark surfaces only, avoiding a dark smudge on light backgrounds).

| Asset | Package Path | Native Size | Used In | SHA-256 |
|---|---|---|---|---|
| Timeline tip glow | `images\timelineGlow.png` | `12×12` | Now Playing progress line tip | `b50190e9bd3f8b5136860274431a3b8b6e8b8ffb17c5bdee5691f3343a719e83` |
| Radial press halo | `images\star.png` | `104×104` | Pressed round buttons and held album covers | `28265d8252620374b988115df904f54f3578c7d3808d057e5bc4bf74800c35db` |
| Photo tile highlight | `images\highlight_photo.png` | `76×76` | Held picture grid tiles | `610ae9f03e95b5274ded473ec9aa2e3c9c1f0efa550461c503b293e389bcf8ce` |

## Assets that do not scale well (not imported; replaced or omitted)

All remaining visual assets in `NK.bin → skin_default.gem` and `NK.bin → ZIE_Skins.gem` are low-resolution rasters authored for a `272×480` screen (~`4×` upscale on modern phones). Upscaling hard-edged rasters produces visible blur and stair-stepping.

### 1. Action, transport, and navigation icons (`skin_default.gem`)

| Firmware Asset(s) | Native Size | Why It Doesn't Scale | Gemstone Vector Replacement |
|---|---|---|---|
| `action_play.png`, `mc_play.png` | `64×64`, `88×88` | Hard diagonal triangle edges blur at `3×–4×` | `GemIcon.Play` (`Glyphs.kt`) |
| `mc_pause.png` | `88×88` | Crisp vertical bars soften on upscale | `GemIcon.Pause` (`Glyphs.kt`) |
| `mc_next.png`, `mc_prev.png` | `88×88` | Twin triangles + bar blur on upscale | `GemIcon.Next`, `GemIcon.Previous` (`▶▶\|`, `\|◀◀` in `Glyphs.kt`) |
| `action_playStart.png` | `64×64` | Small sharp glyph blurs on upscale | `GemIcon.FromStart` (`Glyphs.kt`) |
| `action_add.png`, `mc_volumeup.png` | `64×64`, `88×88` | Sharp orthogonal bars soften on upscale | `GemIcon.Add`, `GemIcon.VolumeUp`, `GemIcon.ZoomIn` (flat-ended Metro plus in `Glyphs.kt`) |
| `action_subtract.png`, `mc_volumedown.png` | `64×64`, `88×88` | Sharp horizontal bar softens on upscale | `GemIcon.VolumeDown`, `GemIcon.ZoomOut` (flat-ended Metro minus in `Glyphs.kt`) |
| `back.png` | `88×88` | 45° arrow wings stair-step on upscale | `GemIcon.Back`, `GemIcon.Forward` (flat-ended Metro arrow in `Glyphs.kt`) |
| `action_shuffle.png` | `64×64` | Crossing curved arrowheads blur at `3×–4×` | `GemIcon.Shuffle` (twin upward-crossing Metro arrows in `Glyphs.kt`) |
| `action_repeat.png` | `64×64` | Circular arc + arrowhead blur at `3×–4×` | `GemIcon.Repeat` (open circular loop + arrowhead in `Glyphs.kt`) |
| `action_rate.png`, `action_hate.png` | `64×64` | Heart contour and split crack blur on upscale | `GemIcon.Heart`, `GemIcon.HeartFull`, `GemIcon.HeartBroken` (solid split-half broken heart in `Glyphs.kt`) |
| `action_expand.png` | `64×64` | Stacked small triangles blur on upscale | `GemIcon.More` (stacked twin triangles in `Glyphs.kt`) |
| `action_check.png` | `32×32` | Tiny `32×32` raster pixelates heavily | `GemIcon.Done` (flat-ended Metro checkmark in `Glyphs.kt`) |
| `*_glow.png` (26 files) | `32×32`–`88×88` | Baked low-res icon + Gaussian blur sprite | Live native-resolution `BlurredIcon` over vector `Glyphs` (`RoundButton.kt`) |

### 2. Unused or Zune-hardware-specific rasters (`skin_default.gem`, `ZIE_Skins.gem`)

| Firmware Asset(s) | Native Size | Why Not Imported |
|---|---|---|
| `background.png` | `274×482` | 1× Zune HD wallpaper; visibly soft/blocky at `1080×2424` and fights system light/dark themes |
| `default_usercard_Background.png`, `friend_card.png`, `default_user_tile.png` | `256×140`, `260×144`, `64×64` | Low-res Zune Social card artwork; gemstone has no Zune Social profile card |
| `box_black.png`, `box_white.png`, `box_playlists.png`, `box_frame.png`, `default_album_art.png` | `1×1`–`24×24` | Tiny solid/bordered squares; drawn natively as crisp Compose `drawRect` / `Stroke` |
| `star_small.png` | `24×24` | Redundant with `star.png` (`104×104`) |
| `action_cart.png`, `action_collection.png`, `action_fullscreen.png`, `action_playlist.png`, `action_save.png`, `action_search.png`, `action_send.png`, `action_widescreen.png`, `unavailable.png` | `48×48`–`64×64` | Low-res rasters for actions either not present or already served by vector `Glyphs` (`Send`, `Install`, `Remove`, `Open`, `Mix`) |
| `keyboard_*.png` (7 files) | `32×32`–`180×68` | Zune HD on-screen keyboard chrome; Android supplies the system IME |
| `wifi_0..3.png`, `thumb_wifistate_0..4.png`, `chargeIcon.png` | `16×16`–`24×24` | Tiny device status bar icons; Android owns the status bar |
| `settings_HDMI.png`, `settings_composite.png`, `settings_logo.png`, `zune.png` | `50×20`–`140×160` | Zune HD dock TV-out diagrams and brand marks |
| `ZIE_Skins.gem` (`ieIcon_*.png`, 11 files) | `20×32`–`32×32` | Tiny `32×32` browser bar icons; gemstone opens the phone's default browser |

### 3. Other non-UI files in `EXT.bin`

- **Desktop web/symbol fonts** (`arial*.ttf`, `times*.ttf`, `cour.ttf`, `georgia*.ttf`, `trebuc*.ttf`, `verdana*.ttf`, `impact.ttf`, `ariblk.ttf`, `wingding.ttf`, `webdings.ttf`): used only by the Zune HD web browser, not the shell UI.
- **Hardware/media blobs** (`nvmm_*.axf`, `hdrfirmware.bin`, `athwlan2_0.bin.z77`, `Acs_*.hex`, `runtimeZune.v3.1.zcp`, `Dictionary.dat`, `*.p7b`, `Dismiss*.png`, `DefaultAd.png`): Tegra/radio/XNA/dictionary firmware components unrelated to Android UI rendering.
