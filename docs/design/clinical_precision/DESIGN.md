---
name: Clinical Precision
colors:
  surface: '#131315'
  surface-dim: '#131315'
  surface-bright: '#39393b'
  surface-container-lowest: '#0e0e10'
  surface-container-low: '#1c1b1d'
  surface-container: '#201f22'
  surface-container-high: '#2a2a2c'
  surface-container-highest: '#353437'
  on-surface: '#e5e1e4'
  on-surface-variant: '#bbcac6'
  inverse-surface: '#e5e1e4'
  inverse-on-surface: '#313032'
  outline: '#859490'
  outline-variant: '#3c4947'
  surface-tint: '#4fdbc8'
  primary: '#4fdbc8'
  on-primary: '#003731'
  primary-container: '#14b8a6'
  on-primary-container: '#00423b'
  inverse-primary: '#006b5f'
  secondary: '#89ceff'
  on-secondary: '#00344d'
  secondary-container: '#00a2e6'
  on-secondary-container: '#00344e'
  tertiary: '#ffb59e'
  on-tertiary: '#5e1800'
  tertiary-container: '#f38764'
  on-tertiary-container: '#6c2106'
  error: '#ffb4ab'
  on-error: '#690005'
  error-container: '#93000a'
  on-error-container: '#ffdad6'
  primary-fixed: '#71f8e4'
  primary-fixed-dim: '#4fdbc8'
  on-primary-fixed: '#00201c'
  on-primary-fixed-variant: '#005048'
  secondary-fixed: '#c9e6ff'
  secondary-fixed-dim: '#89ceff'
  on-secondary-fixed: '#001e2f'
  on-secondary-fixed-variant: '#004c6e'
  tertiary-fixed: '#ffdbd0'
  tertiary-fixed-dim: '#ffb59e'
  on-tertiary-fixed: '#3a0b00'
  on-tertiary-fixed-variant: '#7c2d11'
  background: '#131315'
  on-background: '#e5e1e4'
  surface-variant: '#353437'
typography:
  display-lg:
    fontFamily: Geist
    fontSize: 48px
    fontWeight: '700'
    lineHeight: '1.1'
    letterSpacing: -0.04em
  headline-lg:
    fontFamily: Geist
    fontSize: 32px
    fontWeight: '600'
    lineHeight: '1.2'
    letterSpacing: -0.02em
  headline-lg-mobile:
    fontFamily: Geist
    fontSize: 24px
    fontWeight: '600'
    lineHeight: '1.2'
    letterSpacing: -0.02em
  title-md:
    fontFamily: Geist
    fontSize: 20px
    fontWeight: '500'
    lineHeight: '1.4'
    letterSpacing: -0.01em
  body-base:
    fontFamily: Geist
    fontSize: 14px
    fontWeight: '400'
    lineHeight: '1.6'
    letterSpacing: 0em
  label-sm:
    fontFamily: Geist
    fontSize: 12px
    fontWeight: '500'
    lineHeight: '1.2'
    letterSpacing: 0.02em
  mono-data:
    fontFamily: Geist Mono
    fontSize: 13px
    fontWeight: '400'
    lineHeight: '1.4'
rounded:
  sm: 0.25rem
  DEFAULT: 0.5rem
  md: 0.75rem
  lg: 1rem
  xl: 1.5rem
  full: 9999px
spacing:
  unit: 4px
  xs: 4px
  sm: 8px
  md: 16px
  lg: 24px
  xl: 40px
  container-max: 1440px
  gutter: 24px
  margin-mobile: 16px
---

## Brand & Style

This design system embodies a "Clinical Precision" aesthetic—merging high-end SaaS sophistication with the mission-critical reliability of healthcare. The brand personality is authoritative yet unobtrusive, prioritizing data density and clarity without sacrificing a premium, tactile feel.

The design style is **Dark Minimalism with Glassmorphic accents**. It draws heavily from modern developer-centric tools, utilizing deep blacks, subtle border treatments, and purposeful use of translucency to create a sense of depth and hierarchy. The emotional response should be one of calm control, high-tech efficiency, and absolute trust. 

Key visual drivers include:
- **Depth through Layering:** Using varying shades of charcoal and translucent panels to stack information.
- **Luminous Accents:** Small, high-energy pops of color (Teal/Emerald) against an expansive dark canvas.
- **Technical Rigor:** Precise alignment, consistent stroke weights, and high-quality typography that feels engineered.

## Colors

The palette is anchored in a monochromatic dark range to minimize eye strain during long clinical shifts and to provide a "premium" backdrop for data visualization.

- **Core Neutrals:** The primary background uses a near-black charcoal (#09090b). Secondary surfaces (#18181b) provide enough contrast for structural separation without breaking the dark aesthetic.
- **The Glow (Primary):** Teal (#14b8a6) is used exclusively for primary actions, active states, and critical progress indicators. It should feel "luminous" against the dark background.
- **Glass Effects:** Translucent panels use `rgba(24, 24, 27, 0.7)` with a `backdrop-filter: blur(12px)`.
- **Semantic Clarity:** Status colors are slightly desaturated to ensure they don't vibrate against the dark background while remaining instantly recognizable.

## Typography

This design system utilizes **Geist** for its systematic, technical appearance and exceptional legibility at small sizes—critical for medical records and data tables.

- **Headings:** Large, bold, and tightly tracked. They should feel authoritative.
- **Body Text:** Optimized for readability with a slightly generous line-height (1.6) to prevent data fatigue.
- **Muted Labels:** Use the `label-sm` style for secondary metadata, such as timestamps or table headers. These are intentionally low-contrast to keep the focus on primary data.
- **Data Display:** For numerical values, patient IDs, or laboratory results, use the Monospace variant of Geist to ensure tabular alignment and clarity.

## Layout & Spacing

The layout philosophy follows a **Fluid Grid with Fixed Constraints**. Content is centered within a maximum width of 1440px, but individual components and cards within the layout stretch to fill their containers.

- **Rhythm:** A 4px base unit governs all spacing. Vertical rhythm should prioritize grouping related data (using `sm` and `md`) while separating major sections with `xl`.
- **Data Tables:** Tables should use a "Compact" vertical rhythm (8px padding) to maximize information density.
- **Adaptive Behavior:** 
    - **Desktop:** 12-column grid, 24px gutters.
    - **Tablet:** 8-column grid, 16px gutters.
    - **Mobile:** Single column, 16px side margins. Large headings should scale down to the `mobile` variant defined in typography.

## Elevation & Depth

Visual hierarchy in this design system is established through **Tonal Layering** and **Ambient Glows** rather than traditional heavy shadows.

- **Base Layer (L0):** The deep charcoal (#09090b) background.
- **Surface Layer (L1):** Cards and secondary containers (#18181b).
- **Glass Layer (L2):** Overlays, dropdowns, and modals using a translucent finish with a 1px border (`rgba(255,255,255, 0.1)`).
- **Active State Glow:** Primary elements (like active navigation items or focused inputs) use a soft outer glow: `box-shadow: 0 0 20px rgba(20, 184, 166, 0.15)`.
- **Borders as Depth:** Use 1px solid borders for all containers. Avoid drop shadows on cards; use the color contrast between L0 and L1 to define edges.

## Shapes

The shape language is controlled and modern. We use **Rounded** (8px) corners as the standard for all functional elements to soften the technical aesthetic and provide a professional, approachable feel.

- **Standard Elements:** 8px (0.5rem) for buttons, input fields, and small cards.
- **Large Containers:** 16px (1rem) for main dashboard sections and AI summary panels.
- **Interactive Triggers:** Search bars and specific chips may use the "Pill" style (full radius) to distinguish them from structural data containers.

## Components

- **Buttons:** 
    - *Primary:* Solid Teal (#14b8a6) with white or black text depending on legibility. 
    - *Secondary:* Ghost style with a subtle 1px border and a hover state that fills with a low-opacity teal.
- **AI Summary Cards:** Distinctive glassmorphic panels with a 1px "gradient border" that cycles subtly through Teal and Blue. Use a slightly higher backdrop blur (20px).
- **Statistics Cards:** Minimalist. Large mono-spaced numbers. Use a small sparkline graph in the background using a desaturated teal stroke.
- **Data Tables:** No vertical lines. Horizontal lines should be `1px solid rgba(255,255,255,0.05)`. Header row uses `label-sm` typography with an uppercase transform.
- **Input Fields:** Background matches the surface color (#18181b). Focus state triggers the primary teal border and a soft glow.
- **Chips/Status Badges:** Small, subtle background tint with a high-contrast dot (e.g., a green dot for "Confirmed") to ensure quick scanning.
- **Ambient Lighting:** In high-level dashboard views, use large, extremely diffused background "blobs" of color at 5% opacity to break up the monochromatic space.