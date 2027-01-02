# Teaching with WordBingo

## Prepare a lesson

1. In **Create Room**, set the number of questions, clue type and timer. Use the built-in vocabulary or check **Use custom vocabulary**.
2. For a first custom game, choose **10** questions and **Synonyms Only**, then download and import the [example list](../client/public/synonyms.tsv). You can also paste rows directly. Importing replaces the draft in the editor.
3. Enter one row per question, in lesson order, without a header. Separate the four fields with tabs or pipes. Each row needs a board word, the clue shown to learners, a definition and an example sentence.

```text
swift | rapid | Moving quickly. | A swift fox ran past.
calm | peaceful | Free from worry. | The lake was calm.
```

The example above shows two rows. Supply exactly 10, 15, 20, 25 or 30 nonblank rows to match your settings. For **Mixed**, use a synonym on odd-numbered rows and an antonym on even-numbered rows. With **Antonyms Only**, a suitable clue for *swift* is *slow*. Set difficulty to choose the extra words that fill out the board. The app preserves the question order and shuffles the board.

Use a single English word of at most 30 characters. Clues may contain spaces and can be up to 50 characters. Words and clues can include apostrophes and hyphens. Keep definitions and examples within 300 characters each and avoid tabs and pipes inside fields. The editor accepts UTF-8 text or TSV files up to 31,000 bytes and checks the request size. Words and clues must be unique, and no clue may be a board word. Review the vocabulary yourself for meaning and age suitability. The validator checks structure and duplicates.

**Privacy.** Custom lists stay with their room and bypass the optional word generator and shared cache. Use lesson material only. Players see the current clue during play and review material after the game. Production removes expired rooms and their lessons on the configured retention schedule. Backups have their own lifetime.

## Invite the class

In the lobby, open **Share QR code and link**. Display the QR code or copy the invite. With clipboard access blocked, select the link directly. The QR image is generated in the browser. It includes the site address and six-character room code. Anyone with the link can attempt to join, so share it with your group only.

A learner enters a name and submits the form. A full room keeps the form filled for retry. An expired invite needs a new room code. Use an HTTPS address that the learners’ devices can reach. A localhost invite reaches the scanning device itself.

## Hear the clue

On a browser with an installed local English voice, select **Read clues aloud** during the game or use **Replay clue** once. The cue includes the requested relationship and the visible clue. Spoken clues stop at a round change or when leaving the game. In the review, **Pronounce** speaks a selected answer word. Audio is opt-in and uses a local speech voice. Browser and operating system support varies. The text stays visible without a voice.

## Review and practise

- **Private practice** draws from your wrong answers and skipped questions. A perfect score unlocks a replay with every word. Try a choice, review the definition and example, and advance through the deck. The original ranking and scores stay unchanged. Closing or reloading discards your practice progress.
- **Adaptive difficulty** starts at two choices for accuracy below 50%, four from 50% to below 80%, and six from 80% up. Two consecutive correct responses move up one step. A miss moves down one. Turn it off before starting a deck for a fixed four choices.
- **Teacher dashboard** is available only to the current host after completion. Open **View class results** to see class accuracy, skipped turns, up to three most missed words, and a breakdown by word. The report excludes the host and removed players and requires at least three ranked learners. No learner names or individual picks are returned by the report.
- **Set up my next game** suggests a level from your original accuracy. **Set up next class game** uses class accuracy. Below 50% steps down one level, 80% or higher steps up one, and intermediate scores keep the current level. Skips count as misses. These suggestions stay between Easy and Hard. Both open an editable form. Create the next room when ready. A new room starts with a fresh list and membership.

Everyone in a live game has the same board, clues, deadlines and scoring rules. No account, long-term learner profile or new tracking service is required.
