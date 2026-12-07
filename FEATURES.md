# Kriya Screen & Feature Map

| Screen / Surface | User Value | Where It Lives |
| --- | --- | --- |
| **Home** | Time-aware greeting, Orb voice/text entry, quick chips, smart suggestions, and recent Activity Cards | Bottom Tab 1 (`HomeScreen`) |
| **Home > Activity** | Full task history with step ticks, plain-word errors, Retry/Fix, Make automation, and safe Undo | `Home` → Activity / Recent |
| **Automations** | Unified hub for Trigger Automations, Routines, and Learned Skills (enable, edit, duplicate, test, swipe-delete) | Bottom Tab 2 |
| **Memory** | Offline Room storage for favorites, facts, and contact aliases (Telugu + English) | Bottom Tab 3 (Privacy-locked) |
| **Settings** | Language, voice/wake-word, message apps, rate limits, backup/restore, Privacy & Advanced tools | Bottom Tab 4 (Privacy-locked) |
| **Settings > Privacy** | Biometric lock (`FLAG_SECURE`), App Blocklist, and Safety Log (filter/export/clear) | `Settings` → Privacy |
| **Settings > Advanced** | Setup Wizard, Self-test, Dry run, Permissions Audit, Crash log, Dump screen, Phone controls, Stats | `Settings` → Advanced |
| **Setup & Status** | Full-screen permission & model readiness page (surfaced via Home status chip / attention banner) | `Home` → Status chip |
| **Floating Bubble & Panel** | System-wide mini orb (long-press: Mic, Type, Teach, Pause, Hide) + single-card command panel | `BubbleService` overlay |
| **Onboarding** | 8-step swipeable first-run setup pager | First launch / `Settings` → Replay |
