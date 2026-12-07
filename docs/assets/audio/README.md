# Site theme music assets

The site shares the two bundled app tracks:

- Main theme: `docs/assets/audio/music_theme_main_erikraft_multi-tool.mp3`
- Classic theme: `docs/assets/audio/music_theme_erikraft_multi-tool.mp3`

The main theme is selected and enabled by default. The floating player loops the selected track on the home page, plugin documentation, and the self-XSS security page. Visitors can change the track or turn playback off; the selection is remembered in local storage.

Browsers may block audible autoplay until the visitor interacts with the page. When that happens, the player remains enabled and offers a one-click resume control.
