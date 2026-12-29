# WordBingo — Design System

> Historical design draft. See the [runtime contract](runtime.md) for implemented behavior and [recovery plan](recovery_plan.md) for delivery scope.
## Neo-Brutalist Playground · Mobile-First · No Gradients

**Version:** 1.0  
**Aesthetic Direction:** Neo-Brutalist Editorial meets Game Energy  
**Philosophy:** Bold flat surfaces. Sharp contrast. Playful tension. Every element earns its space.

---

## 1. Design Principles

| Principle | Rule |
|---|---|
| **Flat over decorative** | No gradients, no shadows with blur, no glassmorphism |
| **Contrast is the style** | Heavy borders, abrupt color blocks, ink-on-paper feel |
| **Mobile-first, always** | Every component designed for 375px first, then scales up |
| **Motion with purpose** | Framer Motion springs only on meaningful interactions |
| **Monospace energy** | Code-like grid system, intentional rawness |
| **Colour blocks, not fills** | Solid accent punches, not washes |

---

## 2. Typography

### Font Stack

```css
/* Google Fonts imports */
@import url('https://fonts.googleapis.com/css2?family=Syne:wght@400;500;600;700;800&family=DM+Mono:wght@400;500&family=Plus+Jakarta+Sans:wght@400;500;600&display=swap');
```

| Role | Font | Weight | Use Case |
|---|---|---|---|
| **Display** | `Syne` | 800 | Page titles, game clue words, hero text |
| **Heading** | `Syne` | 700 | Section headers, card titles |
| **Body** | `Plus Jakarta Sans` | 400/500 | Descriptions, paragraphs, labels |
| **Mono** | `DM Mono` | 400/500 | Room codes, scores, timers, word grid |
| **UI** | `Plus Jakarta Sans` | 600 | Buttons, badges, nav items |

### Type Scale (Mobile-first, rem)

```css
--text-xs:   0.75rem;   /* 12px — badges, captions */
--text-sm:   0.875rem;  /* 14px — labels, helper text */
--text-base: 1rem;      /* 16px — body */
--text-lg:   1.125rem;  /* 18px — card titles */
--text-xl:   1.25rem;   /* 20px — section headers */
--text-2xl:  1.5rem;    /* 24px — page titles */
--text-3xl:  2rem;      /* 32px — display (mobile) */
--text-4xl:  2.75rem;   /* 44px — display (tablet+) */
--text-5xl:  4rem;      /* 64px — hero only (desktop+) */

/* Tracking */
--tracking-tight: -0.03em;   /* display headings */
--tracking-normal: 0em;
--tracking-wide: 0.08em;     /* badges, labels */
--tracking-widest: 0.15em;   /* room codes, all-caps */
```

---

## 3. Color Palette

> **Rule:** Every colour is flat. No alpha blends on backgrounds. No gradients anywhere.

### Core Palette

```css
:root {
  /* Backgrounds */
  --color-paper:    #F5F0E8;   /* warm off-white — primary bg */
  --color-white:    #FFFFFF;   /* cards, surfaces */
  --color-ink:      #1A1A1A;   /* near-black — primary text */
  --color-ink-muted:#5C5C5C;   /* secondary text */
  --color-rule:     #D4CFC6;   /* dividers, borders */

  /* Accent Colours — never more than 2 per screen */
  --color-coral:    #FF4B26;   /* primary accent — CTAs, highlights */
  --color-yellow:   #FFD93D;   /* secondary accent — warnings, streaks */
  --color-teal:     #0BBFB2;   /* tertiary — correct answers, success */
  --color-ink-blue: #1B2A4A;   /* dark panels, nav bg */

  /* Game-Specific */
  --color-correct:  #0BBFB2;   /* correct mark */
  --color-wrong:    #FF4B26;   /* wrong mark */
  --color-neutral:  #E8E3DA;   /* unmarked cell */
  --color-marked:   #FFD93D;   /* selected but not yet revealed */

  /* Dark Mode */
  --color-paper-dark:   #111111;
  --color-surface-dark: #1E1E1E;
  --color-rule-dark:    #2E2E2E;
}
```

### Colour Usage Rules

```
coral   → Primary CTA buttons, error states, wrong answers, bingo badge
yellow  → Streak counter, timers below 5s, selected cells, warnings
teal    → Correct answers, success states, join confirmations
ink-blue → Header/nav, score panels, dark sections
paper   → Page background (light mode)
```

---

## 4. Spacing & Layout

### Spacing Scale

```css
/* Base unit: 4px */
--space-1:  0.25rem;  /* 4px */
--space-2:  0.5rem;   /* 8px */
--space-3:  0.75rem;  /* 12px */
--space-4:  1rem;     /* 16px */
--space-5:  1.25rem;  /* 20px */
--space-6:  1.5rem;   /* 24px */
--space-8:  2rem;     /* 32px */
--space-10: 2.5rem;   /* 40px */
--space-12: 3rem;     /* 48px */
--space-16: 4rem;     /* 64px */
```

### Grid System

```css
/* Mobile-first container */
.container {
  width: 100%;
  padding-inline: var(--space-4);   /* 16px sides on mobile */
  max-width: 480px;                  /* game is best at narrow widths */
  margin-inline: auto;
}

@media (min-width: 768px) {
  .container { padding-inline: var(--space-6); max-width: 720px; }
}
@media (min-width: 1024px) {
  .container { padding-inline: var(--space-8); max-width: 960px; }
}
```

### Border Radius

```css
--radius-sm:   4px;    /* small badges, tags */
--radius-md:   8px;    /* cards, inputs */
--radius-lg:  16px;    /* bottom sheets, modals */
--radius-full: 9999px; /* pills, avatars */
```

### Borders

```css
/* The design system's signature — heavy borders on key elements */
--border-thin:   1px solid var(--color-ink);
--border-medium: 2px solid var(--color-ink);
--border-heavy:  3px solid var(--color-ink);
--border-accent: 3px solid var(--color-coral);
--border-rule:   1px solid var(--color-rule);
```

---

## 5. Component Library

### 5.1 Buttons

```tsx
// Install: shadcn/ui with customised variants

// Variant: Primary (Coral)
<Button variant="primary">
  Start Game
</Button>
// → bg-coral, text-white, border-2 border-ink, font-semibold
// → hover: translate-y-[-2px], active: translate-y-[1px] (Framer Motion spring)

// Variant: Ghost (Outlined)
<Button variant="ghost">
  Leave Room
</Button>
// → bg-transparent, text-ink, border-2 border-ink
// → hover: bg-ink text-paper transition

// Variant: Ink (Dark)
<Button variant="ink">
  View Scoreboard
</Button>
// → bg-ink-blue, text-white, border-2 border-ink-blue

// Size modifiers
<Button size="sm" />  // h-8, px-3, text-sm
<Button size="md" />  // h-11, px-5, text-base  ← default (min 44px tap target)
<Button size="lg" />  // h-14, px-8, text-lg, full-width on mobile
```

### 5.2 Word Grid Cell

```tsx
// The core game component — 5×6 grid of tappable word cells
// Library: Framer Motion for tap/select animation

interface GridCellProps {
  word: string;
  state: 'idle' | 'selected' | 'correct' | 'wrong';
  onSelect: () => void;
  disabled?: boolean;
}

// Styles by state:
// idle     → bg-white border-2 border-rule text-ink
// selected → bg-yellow border-2 border-ink text-ink (spring scale: 0.97)
// correct  → bg-teal border-2 border-ink text-white (spring scale: 1.05)
// wrong    → bg-coral border-2 border-ink text-white shake animation
```

### 5.3 Room Code Display

```tsx
// Monospace, large, letter-spaced
<RoomCode code="WRD4X2" />
// → font-mono text-4xl tracking-widest font-medium
// → bg-paper border-3 border-ink p-4 rounded-md
// → Tap to copy → Sonner toast: "Code copied!"
```

### 5.4 Timer Bar

```tsx
// Framer Motion layoutId progress bar
// Changes colour based on remaining time:
// > 50%  → bg-teal
//   25–50% → bg-yellow
// < 25%  → bg-coral (with pulse animation)

<TimerBar totalSec={20} onExpire={handleExpire} />
// → full-width, h-2 on mobile (h-3 on desktop)
// → border-b-2 border-ink as track
// → Framer Motion: animate={{ width: `${pct}%` }} transition={{ ease: "linear" }}
```

### 5.5 Question Card

```tsx
// The focal element — dramatic, centred, full-width
<QuestionCard
  clueType="antonym"
  clueWord="HAPPY"
  questionNumber={3}
  total={20}
/>
// Layout:
// ┌─────────────────────────────────────┐
// │  03 / 20           [antonym badge]  │  ← DM Mono text-sm
// │                                     │
// │         Find the ANTONYM of         │  ← Plus Jakarta Sans text-sm
// │                                     │
// │              HAPPY                  │  ← Syne 800 text-5xl tracking-tight
// │                                     │
// └─────────────────────────────────────┘
// border-3 border-ink bg-ink-blue text-paper
// Entry: Framer Motion slide-up + fade
```

### 5.6 Score Badge

```tsx
<ScoreBadge score={145} type="bonus" />
// type variants:
// "base"   → bg-paper border-2 border-ink text-ink
// "bonus"  → bg-yellow border-2 border-ink text-ink  
// "streak" → bg-coral text-paper border-2 border-ink
// "bingo"  → bg-teal text-paper border-2 border-ink + sparkle icon
// All: font-mono font-medium text-sm tracking-wide
```

### 5.7 Player List Item

```tsx
<PlayerListItem
  name="Priya"
  isHost={false}
  isYou={true}
  rank={1}
/>
// → Horizontal flex: Avatar | Name + (You) badge | Score
// → Avatar: circle, bg-ink-blue, initials in Syne font
// → border-b border-rule last:border-0
// → Rank 1: left border-l-3 border-coral
```

### 5.8 Bottom Sheet / Drawer (Mobile)

```tsx
// Library: Vaul (vaul.emilkowalski.com)
// Used for: Settings panel (host), Scoreboard details, Definition reveal

import { Drawer } from 'vaul';

<Drawer.Root>
  <Drawer.Trigger>View Settings</Drawer.Trigger>
  <Drawer.Portal>
    <Drawer.Overlay className="fixed inset-0 bg-ink/60" />
    <Drawer.Content className="
      fixed bottom-0 left-0 right-0
      bg-paper rounded-t-2xl border-t-3 border-ink
      p-6 pb-safe
    ">
      {/* Drag handle */}
      <div className="w-12 h-1 bg-rule rounded-full mx-auto mb-6" />
      {children}
    </Drawer.Content>
  </Drawer.Portal>
</Drawer.Root>
```

### 5.9 Toast Notifications

```tsx
// Library: Sonner
import { Toaster, toast } from 'sonner';

// Mount once in layout
<Toaster
  position="top-center"
  toastOptions={{
    classNames: {
      toast: 'font-mono text-sm border-2 border-ink bg-paper text-ink rounded-md',
      success: 'bg-teal text-paper border-ink',
      error: 'bg-coral text-paper border-ink',
    }
  }}
/>

// Usage
toast.success('Room code copied!');
toast('Priya joined the room');
toast.error('Timer expired — no mark awarded');
```

### 5.10 Form Inputs (React Hook Form + Zod)

```tsx
// Library: react-hook-form + @hookform/resolvers + zod

const schema = z.object({
  displayName: z.string().min(2).max(20),
  roomCode: z.string().length(6).toUpperCase(),
});

// Input style:
// bg-white border-2 border-rule focus:border-ink
// h-12 px-4 rounded-md font-body text-base
// placeholder:text-ink-muted
// error state: border-coral
```

### 5.11 Radix UI Primitives

```tsx
// Tooltip — word definition hint (post-reveal)
import * as Tooltip from '@radix-ui/react-tooltip';
// → bg-ink-blue text-paper text-sm font-mono
// → border-2 border-ink rounded-md p-3
// → arrow: border-ink fill-ink-blue

// Switch — game setting toggles (host)
import * as Switch from '@radix-ui/react-switch';
// → track: bg-rule checked:bg-teal border-2 border-ink h-6 w-11
// → thumb: bg-white border-2 border-ink

// Select — difficulty picker, timer picker
import * as Select from '@radix-ui/react-select';
// → trigger: border-2 border-ink h-12 rounded-md
// → content: bg-paper border-2 border-ink rounded-md
// → item: hover:bg-yellow font-mono text-sm
```

---

## 6. Motion Design (Framer Motion)

```tsx
// Install: framer-motion

// Spring config — snappy, game-feel
export const spring = {
  type: "spring",
  stiffness: 500,
  damping: 30,
};

export const gentleSpring = {
  type: "spring",
  stiffness: 200,
  damping: 25,
};

// Page transition
export const pageVariants = {
  initial: { opacity: 0, y: 12 },
  animate: { opacity: 1, y: 0, transition: { duration: 0.25, ease: [0.22, 1, 0.36, 1] } },
  exit:    { opacity: 0, y: -8, transition: { duration: 0.15 } },
};

// Staggered list (player list, grid cells)
export const listVariants = {
  animate: { transition: { staggerChildren: 0.04 } }
};
export const listItemVariants = {
  initial: { opacity: 0, x: -8 },
  animate: { opacity: 1, x: 0, transition: spring },
};

// Question card entrance
export const questionVariants = {
  initial: { opacity: 0, scale: 0.96, y: 20 },
  animate: { opacity: 1, scale: 1, y: 0, transition: gentleSpring },
  exit:    { opacity: 0, scale: 1.04, transition: { duration: 0.1 } },
};

// Grid cell tap
export const cellTapVariants = {
  tap: { scale: 0.93, transition: spring },
};

// Wrong answer shake
export const shakeVariants = {
  shake: {
    x: [0, -6, 6, -4, 4, -2, 2, 0],
    transition: { duration: 0.35 }
  }
};

// Score pop (correct answer reveal)
export const scorePopVariants = {
  initial: { opacity: 0, scale: 0.5, y: 4 },
  animate: { opacity: 1, scale: 1, y: 0, transition: { ...spring, delay: 0.1 } },
};

// Bingo celebration
export const bingoPulse = {
  animate: {
    scale: [1, 1.15, 1, 1.08, 1],
    transition: { duration: 0.5, ease: "easeInOut" }
  }
};
```

---

## 7. Icon System

```tsx
// Library: lucide-react
import {
  Timer,         // countdown
  Hash,          // room code
  Users,         // player count
  Crown,         // host / rank 1
  Zap,           // streak
  Check,         // correct
  X,             // wrong
  Trophy,        // scoreboard
  ArrowRight,    // CTA
  Copy,          // copy code
  LogOut,        // leave room
  Settings2,     // host settings
  Sparkles,      // bingo
  BookOpen,      // word definition
} from 'lucide-react';

// Size tokens
--icon-sm: 16px;   /* inline with text */
--icon-md: 20px;   /* buttons, list items ← default */
--icon-lg: 24px;   /* standalone, nav */
--icon-xl: 32px;   /* empty states, hero */

// Always: strokeWidth={1.5} for a refined feel
```

---

## 8. Page Templates

### 8.1 Home Page (Mobile)

```
┌──────────────────────────┐  375px
│  [WORDBINGO]             │  ← Syne 800 text-3xl, tracking-tight
│  Vocabulary Bingo        │  ← Plus Jakarta body text-sm text-ink-muted
│                          │
│  ┌────────────────────┐  │
│  │  Create Room       │  │  ← Button primary size-lg full-width
│  └────────────────────┘  │
│  ┌────────────────────┐  │
│  │  Join Room ──────► │  │  ← Button ghost size-lg full-width
│  └────────────────────┘  │
│                          │
│  EASY · MEDIUM · HARD    │  ← DM Mono text-xs tracking-widest ink-muted
└──────────────────────────┘
```

### 8.2 Game Screen (Mobile)

```
┌──────────────────────────┐
│ Q 03/20    ████░░░░ 14s  │  ← mono header + timer bar (full width)
├──────────────────────────┤
│                          │
│  Find the ANTONYM of     │  ← body sm, ink-muted
│  ╔════════════════╗      │
│  ║    HAPPY       ║      │  ← Syne 800 large, ink-blue bg
│  ╚════════════════╝      │
│                          │
├──────────────────────────┤
│  SAD   RIGID  VIVID  DIM │  ← 5×6 grid, DM Mono sm
│  COLD  BRAVE  FAST  HUGE │     each cell: border-2, 44px min height
│  ...                     │
└──────────────────────────┘
```

---

## 9. State Colours — Quick Reference

```
Game state      Background    Border         Text
─────────────────────────────────────────────────────
Cell: idle      #FFFFFF       #D4CFC6 (2px)  #1A1A1A
Cell: selected  #FFD93D       #1A1A1A (2px)  #1A1A1A
Cell: correct   #0BBFB2       #1A1A1A (2px)  #FFFFFF
Cell: wrong     #FF4B26       #1A1A1A (2px)  #FFFFFF
Cell: missed    #F5F0E8       #D4CFC6 (2px)  #5C5C5C

Button: primary    #FF4B26    #1A1A1A (2px)  #FFFFFF
Button: ghost      #FFFFFF    #1A1A1A (2px)  #1A1A1A
Button: ink        #1B2A4A    #1B2A4A (2px)  #FFFFFF
Button: disabled   #E8E3DA    #D4CFC6 (2px)  #5C5C5C

Toast: default     #F5F0E8    #1A1A1A (2px)  #1A1A1A
Toast: success     #0BBFB2    #1A1A1A (2px)  #FFFFFF
Toast: error       #FF4B26    #1A1A1A (2px)  #FFFFFF
```

---

## 10. Package List

```json
{
  "dependencies": {
    "framer-motion": "^11.0.0",
    "@radix-ui/react-dialog": "^1.1.0",
    "@radix-ui/react-tooltip": "^1.1.0",
    "@radix-ui/react-switch": "^1.1.0",
    "@radix-ui/react-select": "^2.1.0",
    "@radix-ui/react-slider": "^1.2.0",
    "@radix-ui/react-popover": "^1.1.0",
    "vaul": "^0.9.0",
    "sonner": "^1.5.0",
    "react-hook-form": "^7.51.0",
    "@hookform/resolvers": "^3.3.0",
    "zod": "^3.23.0",
    "zustand": "^4.5.0",
    "lucide-react": "^0.383.0",
    "clsx": "^2.1.0",
    "tailwind-merge": "^2.3.0",
    "class-variance-authority": "^0.7.0"
  },
  "devDependencies": {
    "tailwindcss": "^3.4.0",
    "@tailwindcss/typography": "^0.5.0"
  }
}
```

---

## 11. Tailwind Config Additions

```js
// tailwind.config.js
module.exports = {
  theme: {
    extend: {
      colors: {
        paper:    '#F5F0E8',
        ink:      '#1A1A1A',
        'ink-muted': '#5C5C5C',
        'ink-blue': '#1B2A4A',
        coral:    '#FF4B26',
        yellow:   '#FFD93D',
        teal:     '#0BBFB2',
        rule:     '#D4CFC6',
      },
      fontFamily: {
        display: ['Syne', 'sans-serif'],
        body:    ['Plus Jakarta Sans', 'sans-serif'],
        mono:    ['DM Mono', 'monospace'],
      },
      borderWidth: { '3': '3px' },
      letterSpacing: {
        widest: '0.15em',
      },
    }
  }
}
```

---

*End of Design System*  
*Build with intention. Every pixel serves the game.*