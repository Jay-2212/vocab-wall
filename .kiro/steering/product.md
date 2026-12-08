---
inclusion: always
---
# Product — Vocab Wall

Vocab Wall puts one vocabulary word at a time on Jay's Android home screen (Samsung Galaxy S24 Ultra, 1440x3120, One UI) as a **live wallpaper**. Jay is preparing for MBA entrance exams (CAT / NMAT / XAT verbal ability), so the words are exam-grade English vocabulary.

AI agents (Gemini, Claude, Kiro, any MCP client) feed words in through a **remote MCP server** running on a Cloudflare Worker. The Android app syncs those words and rotates them on the wallpaper.

## Who / what
- Single user (Jay). One shared bearer token ("the Vocab Wall token") protects both MCP and REST.
- Agents call `add_words` after reading Jay's Gemini revision chats; source tags look like `gemini-2026-12-08`.
- The phone shows a new word on every screen-on and every N minutes (default 10), weighted toward unknown and recent words, never repeating until the cycle ends.
- Jay marks words "known" from the app; known words drop out of rotation.

## Quality bar
Jay explicitly does **not** want anything bare-bones. The wallpaper and app must feel polished, minimal and premium — one look only: pure black AMOLED with white/grey type, like a beautifully set page in the dark. Follow `.kiro/steering/design.md` for every visual decision.

## Non-goals
- No accounts, no multi-user, no analytics, no ads.
- No continuous animation loops on the wallpaper (battery).
