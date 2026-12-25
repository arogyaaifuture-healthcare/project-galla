# Home-page demo video (Hindi and English)

The **Watch Demo** button on the home page opens the "How it works" pop-up and plays the demo video at once.

- Files: `frontend/public/demo/galla-demo-hi.mp4`, `galla-demo-en.mp4` (about 5 MB each, 1280×720, voice-over and subtitles burned in) and a poster image for each.
- Language choice, in this order:
  1. The visitor's own choice (the **हिंदी | English** switch above the video), remembered in the browser.
  2. The server's answer from `GET /api/v1/public/demo-language`: Hindi for Uttar Pradesh, Delhi, Haryana, Rajasthan, Madhya Pradesh, Bihar, Jharkhand, Chhattisgarh, Uttarakhand, Himachal Pradesh, Chandigarh and Punjab; English for the rest of India (Tamil Nadu, Telangana and so on) and for other countries.
  3. The browser's language (Hindi if it is Hindi, otherwise English).
- The server reads the headers Cloudflare adds (`CF-IPCountry`, `CF-Region`, `CF-Region-Code`). It stores nothing.
  **`CF-Region` and `CF-Region-Code` appear only when the Cloudflare dashboard setting "Add visitor location headers" (Rules → Transform Rules → Managed Transforms) is on.** Without it the server answers `null` and step 3 decides. No code or deploy file needs to change for this.
- To replace a video, put a new file with the same name in `frontend/public/demo/`. The service worker does not cache `/demo/`.
