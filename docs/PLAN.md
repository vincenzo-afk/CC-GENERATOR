Yes. And I would **not** build this as a simple “brightness/contrast XML generator.” The right project is an **Alight Motion CC authoring engine**: a visual color-grading tool whose output is an Alight Motion-compatible XML project/preset.

Your two examples give us a useful starting specification. The files are Alight Motion XML scenes, and they use actual Alight Motion effect IDs such as `colortune2`, `brightcont2`, `exposure`, `satvib`, `sharpen`, `gaussianblur`, `channelmap`, `threshold`, and `spectralmap`.   The second example uses hard-light color layers, contrast, temperature, ColorTune, exposure, flicker, sharpen and saturation/vibrance.  

# CC Generator — Complete Project Plan

## 1. Product definition

### Working name

I'd temporarily call it:

**CC Forge**

> **Build → preview → tune → export Alight Motion CCs.**

The product should ultimately let someone:

1. Choose a visual style.
2. Adjust parameters.
3. See the result immediately.
4. Generate the underlying effect stack.
5. Export an Alight Motion XML.
6. Import that XML into Alight Motion.
7. Apply the resulting CC to their video.

The important architectural decision:

> **The UI should never directly construct XML.**

Instead:

```text
                 ┌──────────────────────┐
                 │      CC Forge UI     │
                 └──────────┬───────────┘
                            ↓
                 ┌──────────────────────┐
                 │   CC Configuration   │
                 │      JSON / IR       │
                 └──────────┬───────────┘
                            ↓
                 ┌──────────────────────┐
                 │  Color Grade Engine  │
                 └──────────┬───────────┘
                            ↓
                 ┌──────────────────────┐
                 │   Effect Stack IR    │
                 └──────────┬───────────┘
                            ↓
                 ┌──────────────────────┐
                 │ Alight Motion XML    │
                 │     Generator        │
                 └──────────┬───────────┘
                            ↓
                 ┌──────────────────────┐
                 │      .xml CC         │
                 └──────────────────────┘
```

That separation will matter enormously when you start adding dozens of effects.

---

# 2. Core feature set

## A. CC Creator

The main screen.

### Basic controls

#### Exposure

- Exposure
- Gamma
- Offset

The supplied XML demonstrates these parameters directly. 

#### Brightness / Contrast

- Brightness
- Contrast

The sample uses:

```text
brightness = -0.28
contrast = 0.27
```



#### Saturation

- Saturation
- Vibrance

The examples explicitly use `satvib`. 

#### Highlights / Shadows

- Highlights
- Shadows

Supported by the first sample's `highlightshadow` effect. 

#### Temperature

- Temperature
- Strength

The anime example uses the `colortemperature` effect. 

#### ColorTune

Advanced RGB grading:

- Lift
- Gamma
- Gain

The first sample has all three. 

---

# 3. Advanced color controls

This is where CC Forge becomes substantially more powerful than a basic filter generator.

## RGB channel controls

```text
RED
 ├─ Lift
 ├─ Gamma
 └─ Gain

GREEN
 ├─ Lift
 ├─ Gamma
 └─ Gain

BLUE
 ├─ Lift
 ├─ Gamma
 └─ Gain
```

Eventually:

### Color wheels

```text
      HIGHLIGHTS

SHADOWS    MIDTONES

        GLOBAL
```

Each wheel controls:

- Hue
- Saturation
- Luminance

The UI can translate these into the effect parameters supported by the target XML schema.

---

# 4. Color overlay engine

The supplied files show that CCs aren't necessarily just effect parameters.

They also use enormous rectangle layers as color overlays.

For example, the first file contains a full-frame color layer with:

```text
fillColor
opacity
blending
```

and another layer using `screen`. 

The second uses:

```text
blending="hard-light"
```

with a blue-toned fill. 

So our engine needs:

### Overlay editor

```text
+ Add overlay

Color       [ #658CB3 ]
Opacity     [ 66% ]
Blend mode  [ Hard Light ▼ ]
```

Blend modes should eventually include whatever modes are confirmed compatible with the target Alight Motion version.

Don't hardcode a giant list until we've validated the mapping.

---

# 5. Effect stack editor

This is one of the most important features.

Instead of:

```text
Darkness = 70
Contrast = 40
```

the user sees:

```text
EFFECT STACK

01  Exposure
02  Brightness / Contrast
03  Color Temperature
04  ColorTune
05  Saturation / Vibrance
06  Highlight / Shadow
07  Sharpen
08  Overlay
09  Vignette
```

Each effect can be:

- Enabled/disabled
- Reordered
- Duplicated
- Deleted
- Reset
- Edited

### Drag-and-drop ordering

For example:

```text
Exposure
↓
ColorTune
↓
Contrast
↓
Saturation
↓
Sharpen
```

versus:

```text
Exposure
↓
Sharpen
↓
ColorTune
↓
Contrast
```

can produce different results.

So **effect order must be treated as first-class data**.

---

# 6. Preset system

This is where your friend will probably use it most.

## Built-in presets

Initial set:

### Dark

- Dark cinematic
- Deep blacks
- Dark anime
- Moody
- Night
- Cold dark

### Anime

- Anime cinematic
- Anime dark
- Vibrant anime
- Soft anime
- Blue anime
- Red/purple anime

### Cinematic

- Teal & orange
- Cold cinematic
- Warm cinematic
- Filmic
- Desaturated film
- High contrast

### Social/editing styles

- AMV
- Velocity edit
- Dark edit
- Phonk
- Dramatic
- Moody
- Neon

But these should **not** be arbitrary fake presets.

Each preset should be represented as a reproducible configuration:

```json
{
  "name": "Dark Anime",
  "version": 1,
  "stack": [
    ...
  ]
}
```

---

# 7. Preset randomizer

This could be a surprisingly useful feature.

### "Generate"

Produces controlled variations:

```text
Dark Anime #001
Dark Anime #002
Dark Anime #003
Dark Anime #004
```

But not random garbage.

Use constrained parameter ranges:

```text
contrast: ±10%
saturation: ±8%
temperature: ±12%
shadow: ±10%
overlay opacity: ±5%
```

Then generate visually coherent variations.

---

# 8. AI-assisted CC generation

This should be **Phase 2**, not MVP.

User could type:

> "Make this dark, cold and cinematic but keep skin tones natural."

The AI converts that into:

```text
intent
 ↓
grading parameters
 ↓
effect stack
 ↓
preview
 ↓
XML
```

Or:

> "Give me a dark purple anime CC with strong blacks and slightly brighter highlights."

AI produces the configuration.

### Important architecture

Don't let an LLM directly generate XML.

Instead:

```text
LLM
 ↓
structured CC specification
 ↓
validator
 ↓
grading engine
 ↓
XML generator
```

That prevents malformed XML and unsupported effects.

---

# 9. Image/video preview

This is essential.

The user shouldn't have to export an XML to discover that the CC looks terrible.

## Image preview

Upload:

- JPG
- PNG
- WEBP

Then apply the same internal grading model.

```text
ORIGINAL             CC PREVIEW

[ image ]            [ image ]
```

### Before / After slider

```text
Original |████████████| Graded
```

---

# 10. Video preview

Eventually support:

- MP4
- MOV
- WEBM

For performance, don't process the entire video initially.

Generate:

```text
video
 ↓
proxy / preview frames
 ↓
CC engine
 ↓
preview
```

Then process the selected preview range.

### Timeline

```text
00:00 ───────────────────── 00:15
       ▲
       preview
```

---

# 11. Reference-based CC

This would make the project much more interesting.

User uploads:

### Reference image

> "Make my video look like this."

Then:

```text
SOURCE VIDEO
      +
REFERENCE IMAGE
      ↓
COLOR ANALYSIS
      ↓
TARGET PALETTE
      ↓
CC PARAMETERS
      ↓
PREVIEW
      ↓
XML
```

Possible analysis:

- dominant colors
- luminance distribution
- saturation
- temperature
- contrast
- shadows
- highlights

Then generate an approximate grade.

### Important limitation

This won't magically reproduce every visual effect from a reference image.

It can approximate the **color grade**, not:

- compositing
- lighting
- object-specific grading
- masks
- motion graphics
- source-video differences

That distinction should be explicit.

---

# 12. Histogram

Add:

### RGB histogram

```text
R
G
B
```

and:

### Luminance histogram

This makes the tool much more useful for actual color grading.

---

# 13. Scopes

Later:

### Waveform

Shows brightness distribution.

### RGB parade

Useful for detecting color casts.

### Vectorscope

Useful for saturation/hue.

These are professional-grade features and would differentiate the project from a toy filter generator.

---

# 14. LUT support

Eventually:

### Import LUT

Support common LUT formats such as:

```text
.cube
```

Then:

```text
LUT
 ↓
analyze / approximate
 ↓
CC configuration
 ↓
Alight Motion XML
```

However, this requires care.

A LUT is fundamentally a color transformation, while the available Alight Motion effect stack may not reproduce an arbitrary LUT exactly.

Therefore the system should distinguish:

```text
Exact LUT representation
```

from:

```text
Approximate Alight Motion representation
```

Don't claim exact equivalence unless tested.

---

# 15. Vignette system

Your first sample includes a dark rounded rectangle layer, which can function as part of the overall visual treatment. 

We can expose this as:

```text
Vignette

Amount       ━━━━━━━●
Softness     ━━━━━●━━
Size         ━━━━━━●━
Roundness    ━━━●━━━━
```

---

# 16. Sharpening

The samples use sharpening at different strengths.

One sample uses:

```text
strength = 1.5
radius = 1
```

and another uses:

```text
strength = 0.1
radius = 1
```

 

Expose:

- Strength
- Radius

with safe ranges.

---

# 17. Blur / glow

The first CC also uses Gaussian blur. 

Possible controls:

```text
Blur
 ├─ Strength
 ├─ Blend
 └─ Opacity
```

Later:

### Glow

```text
Threshold
Intensity
Radius
Color
```

But only generate effects confirmed to work in the target Alight Motion version.

---

# 18. Anime-specific controls

Since one supplied preset is explicitly called **4K ANIME CC**, this deserves its own preset category. 

Potential controls:

### Anime contrast

### Cel-style saturation

### Highlight tint

### Shadow tint

### Blue/purple bias

### Skin preservation

### Glow

### Sharpen

### Color separation

The goal isn't to pretend we're recreating anime rendering. It's a **grade designed for anime footage**.

---

# 19. Preset marketplace/export system

Eventually users can:

```text
Save CC
Share CC
Import CC
Export CC
Duplicate CC
Rename CC
Delete CC
```

Preset file:

```text
DarkAnime.ccforge.json
```

Generated output:

```text
DarkAnime.xml
```

This is important because the **native internal format should be ours**, not Alight Motion XML.

---

# 20. CC package format

I'd define our own format.

Example:

```json
{
  "format": "ccforge",
  "version": 1,
  "name": "Dark Anime",
  "author": "...",
  "target": {
    "application": "alight-motion",
    "version": "5.0"
  },
  "canvas": {
    "width": 1920,
    "height": 1080,
    "fps": 30
  },
  "effects": [
    {
      "type": "brightness_contrast",
      "brightness": -0.28,
      "contrast": 0.27
    }
  ]
}
```

Then:

```text
CCForge JSON
       ↓
Target adapter
       ↓
Alight Motion XML
```

Later we could theoretically support other editors.

---

# 21. Alight Motion compatibility layer

This is the technically difficult part.

Create:

```text
targets/
    alight-motion/
        v5/
            effects/
            blend-modes/
            templates/
            serializer/
            validator/
```

Each effect has a mapping:

```text
CCForge effect
       ↓
Alight Motion effect ID
       ↓
XML properties
```

For example:

```text
BrightnessContrast
        ↓
com.alightcreative.effects.brightcont2
        ↓
brightness
contrast
```

The supplied file confirms this mapping for the tested XML. 

Similarly:

```text
Exposure
 ↓
com.alightcreative.effects.exposure
 ↓
exposure
gamma
offset
```



---

# 22. XML validation

Every generated CC should go through:

```text
Configuration
      ↓
Schema validation
      ↓
Parameter validation
      ↓
Effect compatibility
      ↓
XML generation
      ↓
XML validation
      ↓
Export
```

Checks:

### Structural

- valid XML
- correct root
- required attributes
- valid nesting

### Numerical

- valid floats
- valid vectors
- valid colors
- valid opacity
- valid time ranges

### Compatibility

- supported effect IDs
- supported property names
- valid blend modes

---

# 23. XML round-trip testing

This is **critical**.

Build a test suite containing known-good XMLs.

For example:

```text
fixtures/
    cc3.xml
    anime.xml
```

Then:

```text
Known XML
 ↓
Parser
 ↓
Internal representation
 ↓
Serializer
 ↓
Generated XML
```

Compare the semantic structure.

Don't necessarily demand byte-for-byte equality because serialization ordering/formatting may differ.

Instead compare:

```text
scene
layers
effects
properties
colors
values
timing
```

---

# 24. XML parser

Don't only generate XML.

Build:

> **Import existing CC → understand it → edit it → export it.**

That would be a major feature.

For example:

```text
Drop CC 3.xml
        ↓
CC Forge parses it
        ↓
Effect stack appears
```

```text
Colorize
ColorTune
Highlight/Shadow
Sharpen
Saturation/Vibrance
Brightness/Contrast
Exposure
...
```

Then the user can modify it.

This is where your two supplied files become **test fixtures and reverse-engineering references**.

---

# 25. Unsupported effect handling

Suppose someone imports a CC containing an effect we haven't implemented.

Don't crash.

Show:

```text
⚠ Unsupported effect

spectralmap

This effect exists in the imported project but
CC Forge cannot currently edit it.

[ Preserve on export ]
[ Remove ]
```

Ideally:

### Preserve unknown XML

The parser keeps unsupported sections intact.

That allows:

```text
Import
 ↓
modify known effects
 ↓
preserve unknown effects
 ↓
export
```

That's much safer than destroying information.

---

# 26. Effect library

Internally:

```text
effects/
├── exposure
├── brightness-contrast
├── saturation-vibrance
├── color-temperature
├── color-tune
├── highlights-shadows
├── sharpen
├── gaussian-blur
├── colorize
├── channel-map
├── threshold
├── spectral-map
├── gradient-overlay
├── vignette
└── ...
```

Every effect definition should contain:

```json
{
  "id": "...",
  "targetId": "...",
  "properties": {},
  "ranges": {},
  "defaults": {},
  "serializer": "...",
  "parser": "..."
}
```

---

# 27. Project presets

Not just CC presets.

Support:

### 1080p / 30 FPS

### 1080p / 60 FPS

### 1440p / 60 FPS

### 4K / 30 FPS

### 4K / 60 FPS

The second supplied project is 3840×2160 at 30 FPS, so 4K should be a first-class test configuration. 

---

# 28. Timeline parameters

Your samples have explicit timing.

For example:

```text
startTime
endTime
totalTime
fps
```



Therefore the generator should support:

```text
Duration
FPS
Start time
End time
```

Eventually:

### Animated CC parameters

For example:

```text
Contrast
0% ─────────────── 100%

at 0s → 0.10
at 2s → 0.30
at 4s → 0.20
```

This opens the door to animated color effects.

---

# 29. Keyframe engine

Eventually:

```text
Parameter
    ↓
Keyframes
    ↓
Interpolation
```

Support:

- Linear
- Ease in
- Ease out
- Ease in/out

Potentially:

- Bezier
- Step

This moves CC Forge from a static preset generator toward an actual **effect authoring tool**.

---

# 30. "Darkness" smart control

Your friend specifically describes the goal as making colors darker.

Don't make him manually manipulate five parameters.

Create a high-level control:

## Darken

```text
DARKNESS

0 ───────────────● 100
```

Internally it could intelligently modify:

```text
Exposure
Brightness
Contrast
Shadows
Gamma
```

while trying to preserve highlights.

Similarly:

### Cinematic

### Vibrance

### Cold

### Warm

### Moody

### Crisp

### Soft

These are **high-level grading intents** mapped to low-level effects.

---

# 31. Smart protection

A particularly useful feature:

## Highlight protection

If the user increases darkness:

Naive:

```text
everything → darker
```

Better:

```text
shadows → darker
midtones → darker
highlights → partially preserved
```

This prevents the image from simply becoming muddy.

---

# 32. Skin-tone protection

For normal footage:

```text
Darken everything
```

can ruin skin.

A future intelligent mode:

```text
Darkness + Skin Protection
```

attempts to keep skin-region colors closer to the source.

This would require actual image analysis and potentially masks; therefore I'd classify it as **advanced**, not MVP.

---

# 33. Preset comparison

Show:

```text
Original

Dark Anime
Cinematic
Cold
Moody
Vibrant
```

as thumbnails.

User can quickly choose.

---

# 34. Versioning

Every preset gets:

```text
Name
Version
Author
Created
Modified
Target
```

Example:

```text
Dark Anime
v1.4
CC Forge
Alight Motion 5.x
```

This becomes important when Alight Motion changes its internal XML representation.

---

# 35. Export options

### Export XML

```text
DarkAnime.xml
```

### Export CCForge project

```text
DarkAnime.ccforge
```

### Export preset bundle

```text
DarkAnime.ccpack
```

Potentially:

```text
DarkAnime/
 ├── preset.json
 ├── preview.png
 ├── metadata.json
 └── DarkAnime.xml
```

---

# 36. Import

Support:

```text
.ccforge
.ccpack
.xml
```

For XML:

```text
Detect application
        ↓
Detect version
        ↓
Parse
        ↓
Compatibility report
```

---

# 37. Compatibility report

After importing:

```text
CC ANALYSIS

✓ 8 supported effects
✓ 24 supported properties
✓ 2 supported blend modes

⚠ 1 unsupported effect
    spectralmap

⚠ 1 unknown property

Compatibility: 91%
```

This is much better than silently producing a broken file.

---

# 38. Desktop architecture

For you, I'd build this as a **desktop-first application**.

### Recommended stack

```text
Frontend
React + TypeScript

Desktop
Tauri

Core
Rust

Image processing
Rust / GPU optional

XML
Rust XML parser/serializer

Storage
SQLite or local JSON

Rendering
WebView + native processing
```

Why Rust?

Because the core problem isn't a web CRUD application.

You eventually want:

- XML parsing
- serialization
- image processing
- video processing
- deterministic transformations
- validation
- filesystem access

Rust fits this well.

---

# 39. Internal architecture

```text
ccforge/
│
├── apps/
│   └── desktop/
│
├── core/
│   ├── color/
│   ├── effects/
│   ├── presets/
│   ├── parser/
│   ├── serializer/
│   ├── validator/
│   └── compatibility/
│
├── targets/
│   └── alight-motion/
│       └── v5/
│
├── formats/
│   └── ccforge/
│
├── preview/
│   ├── image/
│   └── video/
│
├── presets/
│
├── fixtures/
│
└── tests/
```

---

# 40. The most important abstraction: Effect IR

Don't let UI components know about XML.

Create an intermediate representation.

Example:

```text
BrightnessContrast {
    brightness: -0.28
    contrast: 0.27
}
```

Then:

```text
CCForge IR
     ↓
Alight Motion Adapter
     ↓
brightcont2
```

This gives us future extensibility.

Potentially:

```text
CCForge
   ├── Alight Motion
   ├── DaVinci
   ├── Premiere
   └── Other target
```

Not necessarily something we build now, but the architecture won't prevent it.

---

# 41. AI architecture

If we add AI:

```text
User prompt
      ↓
Intent parser
      ↓
Structured grading specification
      ↓
Constraint validator
      ↓
CC optimization
      ↓
Preview
      ↓
User approval
      ↓
XML
```

Never:

```text
User
 ↓
LLM
 ↓
random XML
```

That would be fragile.

---

# 42. AI prompt examples

User:

> Make this darker and colder.

System:

```json
{
  "intent": {
    "darkness": 0.72,
    "temperature": -0.35
  }
}
```

User:

> Give me a dark purple anime CC with strong contrast.

```json
{
  "style": "anime",
  "darkness": 0.75,
  "contrast": 0.65,
  "shadow_tint": "#...",
  "saturation": 0.35
}
```

Then the deterministic engine turns that into the actual effect stack.

---

# 43. Automated quality tests

Every generated CC should pass:

### XML

- Parseable
- Valid structure

### Numerical

- No NaN
- No infinity
- Valid ranges

### Compatibility

- Supported effect IDs
- Supported property IDs

### Rendering

Render a standard test image.

Then detect:

- completely black output
- completely white output
- extreme clipping
- invalid alpha
- severe saturation

This gives us a basic automated sanity check.

---

# 44. Golden test images

Create a dataset:

```text
tests/images/
    anime.png
    landscape.png
    portrait.png
    night.png
    colorful.png
    lowlight.png
```

For every preset:

```text
input
 ↓
CC
 ↓
output
```

Store expected characteristics.

This lets us detect regressions when modifying the grading engine.

---

# 45. Security / reliability

Because this processes user files:

### Never execute imported XML.

Treat it strictly as data.

### XML parser

Use safe parsing.

Disable:

- external entities
- arbitrary network access
- external resource loading

### File handling

Sandbox imported files.

### Export

Write only to user-selected locations.

---

# 46. UI design

Given your preference for premium interfaces, I'd go with:

```text
┌─────────────────────────────────────────────────────────────┐
│ CC FORGE                                      Export  ⚙     │
├────────────┬────────────────────────────────────────────────┤
│            │                                                │
│ PRESETS    │                 PREVIEW                        │
│            │                                                │
│ Dark       │          ┌──────────────────────┐              │
│ Anime      │          │                      │              │
│ Cinematic  │          │       VIDEO          │              │
│ Custom     │          │                      │              │
│            │          └──────────────────────┘              │
│            │                                                │
│            │     Before ───────●────── After               │
├────────────┴────────────────────────────────────────────────┤
│ EFFECT STACK                                                 │
│                                                              │
│ Exposure             ━━━━━━━━━●━━━━                          │
│ Contrast             ━━━━━━━━●━━━                          │
│ Saturation           ━━━━━●━━━━━━                          │
│ Temperature          ━━━━●━━━━━━━━                          │
│                                                              │
├──────────────────────────────────────────────────────────────┤
│ Original    Dark Anime    Cinematic    Cold    Custom        │
└──────────────────────────────────────────────────────────────┘
```

Minimal, dark, professional.

---

# 47. MVP

Don't build everything above immediately.

The **actual MVP** should be:

### Phase 1

**CC Forge Core**

- React + TypeScript
- Tauri
- Rust core
- CC configuration model
- Effect stack
- Brightness/contrast
- Exposure
- Saturation/vibrance
- Color temperature
- ColorTune
- Highlights/shadows
- Sharpen
- Color overlays
- Opacity
- Blend modes
- Presets
- XML generation
- XML validation
- Import XML
- Export XML
- Basic image preview
- Before/after slider

That is already a legitimate product.

---

# 48. Phase 2

Add:

- Drag-and-drop effect ordering
- XML parser
- Unknown-effect preservation
- Preset editor
- Video preview
- Histogram
- Vignette
- Blur
- More blend modes
- 4K presets
- Keyframes
- Animated parameters

---

# 49. Phase 3

Add the genuinely interesting stuff:

- Reference image matching
- Automatic color analysis
- Smart darkening
- Skin-tone protection
- LUT import
- AI CC generation
- Natural-language editing
- Preset variations
- Color wheels
- Waveform
- RGB parade
- Vectorscope

---

# 50. Phase 4 — ecosystem

Then:

```text
CC Forge
    ↓
CC Library
    ↓
Creator presets
    ↓
Sharing
    ↓
Community
```

Potentially:

- `.ccpack`
- preset metadata
- preview thumbnails
- author profiles
- ratings
- collections
- versioning

But **don't build the social/community layer initially**.

---

# 51. The key technical challenge

There is one thing I want to make very explicit.

We currently have **two examples**, not an official Alight Motion XML specification.

The first file gives us a lot of useful evidence about the XML structure and effect IDs. The second gives us another independent example. But we should **not assume that every effect/property mapping we invent will be accepted by Alight Motion**.

For example, the first file uses:

```text
com.alightcreative.effects.spectralmap
```

with properties such as `phase`, `repeat`, `redColor`, `greenColor`, `blueColor`, etc. 

We know that this exists in the supplied project.

We **do not yet know**, merely from that file, every constraint that Alight Motion imposes on those values.

Therefore the development process needs a:

> **generate → import into Alight Motion → verify → record compatibility**

loop.

---

# 52. Reverse-engineering workflow

This should actually be the first engineering task.

Take the supplied:

```text
CC 3.xml
4K ANIME CC.xml
```

and build a catalog:

| Effect | AM ID | Properties | Example |
|---|---|---|---|
| Brightness/Contrast | `brightcont2` | brightness, contrast | ✓ |
| Exposure | `exposure` | exposure, gamma, offset | ✓ |
| Saturation/Vibrance | `satvib` | saturation, vib | ✓ |
| ColorTune | `colortune2` | lift, gamma, gain | ✓ |
| Sharpen | `sharpen` | strength, radius | ✓ |
| Highlight/Shadow | `highlightshadow` | highlights, shadows | ✓ |
| Gaussian Blur | `gaussianblur` | strength | ✓ |
| Colorize | `colorize` | tint | ✓ |
| Channel Map | `channelmap` | red, green, blue, alpha | ✓ |
| Threshold | `threshold` | threshold, feather, invert, blendMode | ✓ |
| Spectral Map | `spectralmap` | multiple | ✓ |
| Gradient Overlay | `gradientoverlay2` | colors, angle, scale, alpha... | ✓ |

The values above are directly observed in the supplied files.  

Then build the generator from this **verified effect registry**.

---

# 53. Final architecture

The finished system should look like this:

```text
                         ┌─────────────────┐
                         │      USER       │
                         └────────┬────────┘
                                  │
                     prompt / image / video
                                  │
                                  ▼
                    ┌─────────────────────────┐
                    │       CC FORGE UI       │
                    │                         │
                    │ Presets / Controls      │
                    │ Preview / Timeline      │
                    │ Effect Stack             │
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │     CC INTENT / IR      │
                    └────────────┬────────────┘
                                 │
                  ┌──────────────┴──────────────┐
                  │                             │
                  ▼                             ▼
        ┌──────────────────┐          ┌──────────────────┐
        │ Color Grade Core │          │   AI Assistant   │
        │                  │          │                  │
        │ deterministic    │          │ optional         │
        │ transformations  │          │ prompt → IR      │
        └────────┬─────────┘          └────────┬─────────┘
                 │                             │
                 └──────────────┬──────────────┘
                                ▼
                    ┌─────────────────────────┐
                    │     EFFECT STACK IR     │
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │ COMPATIBILITY ENGINE    │
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │ ALIGHT MOTION ADAPTER   │
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │      XML SERIALIZER     │
                    └────────────┬────────────┘
                                 │
                                 ▼
                          `DarkAnime.xml`
                                 │
                                 ▼
                         ┌──────────────┐
                         │ Alight Motion│
                         └──────────────┘
```

## What I'd build first

**Do not start with AI, LUTs, video processing, or a marketplace.**

Start with the technically fundamental pipeline:

> **Import existing XML → parse effect stack → display it → modify it → generate XML → validate it → import the generated XML into Alight Motion → verify visual/result compatibility.**

Once that works reliably, everything else becomes layers on top.

The two files you gave us are therefore perfect **golden fixtures** for V1: `CC 3.xml` gives us the richer multi-effect stack, while `4K ANIME CC.xml` gives us a second, simpler 4K/30-FPS grading structure to test against. CC 3 (3).xml 4K ANIME CC (1).xml

**End goal:** not merely *“a website that makes darker XML files,”* but a proper **CC authoring engine + Alight Motion compatibility layer + visual grading UI**. That is the architecture I'd use if we want this to become a serious tool rather than a one-off script.