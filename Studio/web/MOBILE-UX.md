# XXX!NK mobile browsing

The design draws on five public feedback sources. App-level ratings are included where the platform displays a star score. Reddit thread votes, store ratings, and G2 or Product Hunt scores measure different things, so this is a qualitative sample. The priority order reflects the site's archive and media tasks.

| Feedback source | Observable evidence | Design choice |
| --- | --- | --- |
| [Google Play · VLC for Android](https://play.google.com/store/apps/details?id=org.videolan.vlc&hl=en) | 4.0 stars and roughly 2 million reviews in the sampled listing. VLC supports playing network files. | Make media available in a dedicated File library with inline playback and download. |
| [Apple App Store · Pocket Casts](https://apps.apple.com/us/app/pocket-casts-podcast-player/id414834813?see-all=reviews) | 4.5 stars. Reviews discuss flexible playback and listening controls. | Keep playback user-initiated and remember the last position on this device. |
| [Product Hunt · Readwise](https://www.producthunt.com/products/readwise/reviews) | 4.8 stars across 20 reviews. Reviewers praise the Reader experience. | Add a persistent reader mode on collection and text pages. |
| [G2 · Notion](https://www.g2.com/products/notion/reviews) | 4.6 stars in the sampled listing. Multiple reviews flag precise search as important when collections grow. | Use visible search, collection filters, a results count, and shareable search URLs. |
| [Reddit · r/webdev, March 2026](https://www.reddit.com/r/webdev/comments/1s0l9x8/is_there_some_unwritten_law_now_that_every_single/) | The discussion repeatedly mentions interruptions during reading and navigation. Reddit uses votes rather than star ratings. | Keep core destinations visible and make Share and Search user-initiated. |

Eight friction checks used during the redesign

1. **Page-entry overlays.** Search and the PDF consent dialog open only in response to a visitor action.
2. **Forced sign-in for public browsing.** Browsing public collections, archive pages, and approved downloads is open. Owner and keyed licensing routes retain their access checks.
3. **Autoplay and floating media.** Films, audio, and published videos start on request. The decorative original header can be paused and honors reduced-motion settings.
4. **Auto-advancing carousels.** The original home slideshow uses manual controls.
5. **Hard-to-find navigation.** Mobile retains visible links for core tasks with original destinations in the main menu.
6. **Small or hover-only controls.** Primary controls work with touch and keyboard. The shared mobile navigation uses at least 44-pixel targets.
7. **Endless auto-loading collections.** Collections use explicit pagination or Load more.
8. **Search state lost when sharing or returning.** Collection queries are in the URL and keep their pagination and filter state when applicable.

[October 2025 Reddit discussion](https://www.reddit.com/r/webdev/comments/1nzljp5/whats_a_single_feature_on_a_modern_websites_that/) · [Baymard's mobile web research](https://baymard.com/research/mcommerce-usability) · [Baymard's 2026 mobile app testing](https://baymard.com/research-articles/mobile-app-ux-trends)
