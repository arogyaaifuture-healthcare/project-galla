# Home-page demo video (Hindi and English)

The **Watch Demo** button on the home page opens the "How it works" pop-up and plays the demo video at once.

- Files: `frontend/public/demo/galla-demo-hi.mp4`, `galla-demo-en.mp4` (about 5 MB each, 1280×720, voice-over and subtitles burned in) and a poster image for each.
- Language: the visitor chooses **हिंदी** or **English** when they open the demo. Nothing is guessed from their place or browser, and no location is read. The choice is remembered in their browser, and a switch above the video changes it later.
- Browser translation (for example Chrome's Translate) is not blocked; it translates the page text, not the video.
- To replace a video, put a new file with the same name in `frontend/public/demo/`. The service worker does not cache `/demo/`.
