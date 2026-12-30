Portal Pad Ultra (Theater) 

<img width="2048" height="768" alt="38e314d1f1ac9673caf7dc6fa4ebf94f80cec1499a94513e59cf574bfd1b05be" src="https://github.com/user-attachments/assets/16589f30-6bbd-42f4-9c68-2fcc357204b0" />
  
</p><h3 align="center">A Media-First External Display & AR Theater Experience</h3><p align="center">
  Transform your Android phone into a powerful media remote and theater control center for AR glasses, external displays, TVs, and projectors.
</p><p align="center">
  <b>A media-focused evolution of PortalPad.</b>
</p>---

🎬 About

Portal Pad Theater Dimm is a modified and expanded version of the original PortalPad project, redesigned around entertainment, media consumption, and the external-display theater experience.

While the original PortalPad provides a versatile desktop-style environment for external displays, including multitasking, window management, application launching, and multiple input methods, this version places greater emphasis on watching movies, streaming content, controlling playback, and optimizing the viewing experience.

The goal is simple: make your external display feel more like a personal theater and less like a traditional computer desktop.

Whether you're using XREAL, VITURE, RayNeo, Rokid, compatible AR glasses, an external monitor, or a television, Portal Pad Theater Dimm builds on the original foundation with additional display customization, media controls, and theater-oriented functionality.

✨ What Makes This Version Different?

The original PortalPad is designed as an all-purpose external-display workspace.

Portal Pad Theater Dimm takes that foundation in a different direction.

Original PortalPad| Theater Dimm
Desktop and multitasking focused| Media and theater focused
General-purpose window management| Theater-oriented display controls
Trackpad and remote functionality| Expanded media-control experience
Standard display customization| GPU color tuning and dimming options
General application sizing| Per-app display sizing
General external-display usage| Optimized viewing experience
Traditional interface navigation| Convenient Side Mode
General display functionality| Automatic electrochromic dimming on compatible devices

The underlying PortalPad functionality remains important, but entertainment and viewing comfort are the primary focus of this fork.

🚀 Features & Enhancements

🎥 1. Theater Mode

A theater-oriented experience designed to make external-display viewing more comfortable and immersive.

- Dedicated theater-mode configuration.
- Viewing-oriented display behavior.
- Display customization for different viewing preferences.
- A foundation for separating entertainment use from traditional desktop use.

🎛️ 2. Easy-to-Use Side Mode

A convenient Side Mode provides a simplified and accessible way to interact with Portal Pad without needing to navigate the full interface.

Designed with usability and media consumption in mind, Side Mode makes frequently used controls easier to reach while keeping the experience streamlined.

- Quick access to commonly used controls.
- Simplified interaction with the external-display experience.
- Convenient access while watching movies or streaming content.
- Less need to switch between full interface screens.
- Designed to complement the media remote and theater experience.

The goal is to make controlling your entertainment experience easier, more intuitive, and less distracting.

🌑 3. Display Dimming & OLED Black Options

Additional display-management options give users more control over how their external-display session behaves.

- Keep-screen-on mode.
- Dim-screen mode.
- OLED black overlay mode.
- Configurable display behavior while maintaining an active external-display session.

These options are particularly useful when using AR glasses and wanting to minimize unnecessary light from the phone or adjust the viewing environment.

🕶️ 4. Automatic Electrochromic Dimming

For compatible VITURE devices, Portal Pad Theater Dimm includes electrochromic lens dimming support.

This allows compatible electrochromic lenses to automatically adjust their tint through the integrated electrochromic configuration functionality.

- Automatic electrochromic dimming on supported devices.
- Integrated VITURE electrochromic configuration.
- Customizable electrochromic behavior.
- Improved viewing comfort and control over lens transparency.

This feature is particularly useful for creating a more immersive personal theater experience without having to manually adjust lens tint every time.

Automatic electrochromic functionality requires compatible hardware and appropriate device support.

🎨 5. GPU Color Processing

One of the major enhancements is the GPU-based color pipeline.

Users can customize the external display's appearance through:

- Brightness adjustment.
- Contrast adjustment.
- Saturation adjustment.
- Color temperature.
- Individual red, green, and blue color gain adjustments.
- GPU color-processing toggle.

The GPU pipeline can also be disabled to reduce processing overhead on lower-powered devices.

📺 6. Per-App Display Sizing

Different applications can benefit from different display sizes.

The per-app sizing functionality introduces configurable application scaling, with supported size settings in the 70–100% range.

This provides more flexibility when switching between streaming applications, browsers, and other external-display applications.

📊 7. Performance HUD

For users who want visibility into display performance, the project includes an optional performance overlay.

Available information includes:

- Delivered FPS.
- Frame rendering time.
- Active display resolution.
- Refresh rate.
- VSync and dropped-frame estimates.
- Configurable HUD positioning.

This is especially useful when experimenting with different display resolutions and refresh rates.

🎮 8. Expanded Media Controls

The media interface receives particular attention in this version.

The media control panel includes:

- Album artwork.
- Track title and artist information.
- Playback progress and scrubbing.
- Play and pause.
- Previous and next track.
- Ten-second rewind and forward controls.
- Additional fast-forward and rewind controls.
- Directional navigation and OK/select controls.
- System media-volume slider.
- Live volume information.

The goal is to make controlling media from your phone more convenient without constantly interacting directly with the external display.

👆 9. Media-Oriented Gestures

PortalPad's gesture functionality is extended with configurable actions.

Supported gesture actions include:

- Three-finger swipe gestures.
- Configurable actions for individual swipe directions.
- Media playback actions.
- Volume adjustments.
- Rewind and forward navigation.
- Three-finger tap playback control.
- Optional application launching through gestures.

These controls help make the phone a more practical entertainment remote.

🥽 10. External Display Customization

The original external-display foundation is retained and expanded with additional customization options.

- Aspect-ratio selection.
- Virtual-screen size adjustment.
- Display DPI customization.
- External refresh-rate selection.
- Independent display preferences.
- Custom wallpapers.
- External display color customization.
- VITURE electrochromic configuration.

🔧 11. Original PortalPad Functionality

This fork retains many of the capabilities that made the original project useful:

- Trackpad input.
- Air Mouse controls.
- Remote control interface.
- Physical Bluetooth and USB mouse support.
- External-display cursor management.
- Application dock.
- Application drawer.
- Keyboard relay.
- Customizable navigation controls.
- Shizuku and root support.
- Display connection management.
- Session and settings backup functionality.
- Desktop and multitasking capabilities.

These features provide the foundation for the additional theater-focused enhancements.

---

📱 Compatibility & Requirements

Portal Pad Theater Dimm builds upon the original PortalPad Android architecture.

Requirements:

- Android 11 or newer (API 30+).
- Android device with USB-C DisplayPort Alt Mode.
- Compatible external display or AR glasses.
- Shizuku or root access for elevated display and input functionality.
- USB-C connection capable of supporting external video output.

Compatible display categories:

- XREAL AR glasses.
- VITURE XR glasses.
- RayNeo glasses.
- Rokid glasses.
- HDMI monitors.
- External TVs and projectors.
- Other compatible USB-C external displays.

Compatibility and performance depend on the Android device, manufacturer software, display hardware, and available system permissions.

Electrochromic dimming is limited to compatible devices and hardware.

🛠️ Building the Project

Android Studio

1. Clone or download this repository.
2. Open the project in Android Studio.
3. Allow Gradle to synchronize.
4. Connect a compatible Android device.
5. Build and install the application.

Command Line

Windows:

gradlew.bat assembleDebug

Linux / macOS:

./gradlew assembleDebug

The generated APK will be located at:

app/build/outputs/apk/debug/app-debug.apk

🧬 Project Origins & Credits

This project is a fork and continuation of the original PortalPad project.

Special thanks to:

Smart-Home-User

Original project:

https://github.com/Smart-Home-User/PortalPad

The original developer created the foundation for external-display management, trackpad controls, Air Mouse functionality, remote controls, application management, and the underlying display architecture.

Portal Pad Theater Dimm builds upon that work with additional development focused on:

- Media-focused functionality.
- Theater-oriented display features.
- Easy-to-use Side Mode.
- Automatic electrochromic dimming on compatible devices.
- GPU color processing.
- Display dimming options.
- Performance monitoring.
- Application-specific display customization.
- Expanded media controls and gestures.

Full credit and recognition go to the original creator for the foundation and inspiration behind this project.

Please visit and support the original repository as well.

📜 License

This project is distributed under the MIT License, following the licensing of the original PortalPad project.

See the "LICENSE" (LICENSE) file for licensing terms and conditions.

---

<p align="center">
  <b>PORTAL PAD THEATER DIMM</b><br>
  A different way to experience your external display.
</p>

</p><h3 align="center">A Media-First External Display & AR Theater Experience</h3><p align="center">
  Transform your Android phone into a powerful media remote and theater control center for AR glasses, external displays, TVs, and projectors.
</p><p align="center">
  <b>A media-focused evolution of PortalPad.</b>
</p>---

🎬 About

Portal Pad Theater Dimm is a modified and expanded version of the original PortalPad project, redesigned around entertainment, media consumption, and the external-display theater experience.

While the original PortalPad provides a versatile desktop-style environment for external displays, including multitasking, window management, application launching, and multiple input methods, this version places greater emphasis on watching movies, streaming content, controlling playback, and optimizing the viewing experience.

The goal is simple: make your external display feel more like a personal theater and less like a traditional computer desktop.

Whether you're using XREAL, VITURE, RayNeo, Rokid, compatible AR glasses, an external monitor, or a television, Portal Pad Theater Dimm builds on the original foundation with additional display customization, media controls, and theater-oriented functionality.

✨ What Makes This Version Different?

The original PortalPad is designed as an all-purpose external-display workspace.

Portal Pad Theater Dimm takes that foundation in a different direction.

Original PortalPad| Theater Dimm
Desktop and multitasking focused| Media and theater focused
General-purpose window management| Theater-oriented display controls
Trackpad and remote functionality| Expanded media-control experience
Standard display customization| GPU color tuning and dimming options
General application sizing| Per-app display sizing
General external-display usage| Optimized viewing experience
Traditional interface navigation| Convenient Side Mode
General display functionality| Automatic electrochromic dimming on compatible devices

The underlying PortalPad functionality remains important, but entertainment and viewing comfort are the primary focus of this fork.

🚀 Features & Enhancements

🎥 1. Theater Mode

A theater-oriented experience designed to make external-display viewing more comfortable and immersive.

- Dedicated theater-mode configuration.
- Viewing-oriented display behavior.
- Display customization for different viewing preferences.
- A foundation for separating entertainment use from traditional desktop use.

🎛️ 2. Easy-to-Use Side Mode

A convenient Side Mode provides a simplified and accessible way to interact with Portal Pad without needing to navigate the full interface.

Designed with usability and media consumption in mind, Side Mode makes frequently used controls easier to reach while keeping the experience streamlined.

- Quick access to commonly used controls.
- Simplified interaction with the external-display experience.
- Convenient access while watching movies or streaming content.
- Less need to switch between full interface screens.
- Designed to complement the media remote and theater experience.

The goal is to make controlling your entertainment experience easier, more intuitive, and less distracting.

🌑 3. Display Dimming & OLED Black Options

Additional display-management options give users more control over how their external-display session behaves.

- Keep-screen-on mode.
- Dim-screen mode.
- OLED black overlay mode.
- Configurable display behavior while maintaining an active external-display session.

These options are particularly useful when using AR glasses and wanting to minimize unnecessary light from the phone or adjust the viewing environment.

🕶️ 4. Automatic Electrochromic Dimming

For compatible VITURE devices, Portal Pad Theater Dimm includes electrochromic lens dimming support.

This allows compatible electrochromic lenses to automatically adjust their tint through the integrated electrochromic configuration functionality.

- Automatic electrochromic dimming on supported devices.
- Integrated VITURE electrochromic configuration.
- Customizable electrochromic behavior.
- Improved viewing comfort and control over lens transparency.

This feature is particularly useful for creating a more immersive personal theater experience without having to manually adjust lens tint every time.

Automatic electrochromic functionality requires compatible hardware and appropriate device support.

🎨 5. GPU Color Processing

One of the major enhancements is the GPU-based color pipeline.

Users can customize the external display's appearance through:

- Brightness adjustment.
- Contrast adjustment.
- Saturation adjustment.
- Color temperature.
- Individual red, green, and blue color gain adjustments.
- GPU color-processing toggle.

The GPU pipeline can also be disabled to reduce processing overhead on lower-powered devices.

📺 6. Per-App Display Sizing

Different applications can benefit from different display sizes.

The per-app sizing functionality introduces configurable application scaling, with supported size settings in the 70–100% range.

This provides more flexibility when switching between streaming applications, browsers, and other external-display applications.

📊 7. Performance HUD

For users who want visibility into display performance, the project includes an optional performance overlay.

Available information includes:

- Delivered FPS.
- Frame rendering time.
- Active display resolution.
- Refresh rate.
- VSync and dropped-frame estimates.
- Configurable HUD positioning.

This is especially useful when experimenting with different display resolutions and refresh rates.

🎮 8. Expanded Media Controls

The media interface receives particular attention in this version.

The media control panel includes:

- Album artwork.
- Track title and artist information.
- Playback progress and scrubbing.
- Play and pause.
- Previous and next track.
- Ten-second rewind and forward controls.
- Additional fast-forward and rewind controls.
- Directional navigation and OK/select controls.
- System media-volume slider.
- Live volume information.

The goal is to make controlling media from your phone more convenient without constantly interacting directly with the external display.

👆 9. Media-Oriented Gestures

PortalPad's gesture functionality is extended with configurable actions.

Supported gesture actions include:

- Three-finger swipe gestures.
- Configurable actions for individual swipe directions.
- Media playback actions.
- Volume adjustments.
- Rewind and forward navigation.
- Three-finger tap playback control.
- Optional application launching through gestures.

These controls help make the phone a more practical entertainment remote.

🥽 10. External Display Customization

The original external-display foundation is retained and expanded with additional customization options.

- Aspect-ratio selection.
- Virtual-screen size adjustment.
- Display DPI customization.
- External refresh-rate selection.
- Independent display preferences.
- Custom wallpapers.
- External display color customization.
- VITURE electrochromic configuration.

🔧 11. Original PortalPad Functionality

This fork retains many of the capabilities that made the original project useful:

- Trackpad input.
- Air Mouse controls.
- Remote control interface.
- Physical Bluetooth and USB mouse support.
- External-display cursor management.
- Application dock.
- Application drawer.
- Keyboard relay.
- Customizable navigation controls.
- Shizuku and root support.
- Display connection management.
- Session and settings backup functionality.
- Desktop and multitasking capabilities.

These features provide the foundation for the additional theater-focused enhancements.

---

📱 Compatibility & Requirements

Portal Pad Theater Dimm builds upon the original PortalPad Android architecture.

Requirements:

- Android 11 or newer (API 30+).
- Android device with USB-C DisplayPort Alt Mode.
- Compatible external display or AR glasses.
- Shizuku or root access for elevated display and input functionality.
- USB-C connection capable of supporting external video output.

Compatible display categories:

- XREAL AR glasses.
- VITURE XR glasses.
- RayNeo glasses.
- Rokid glasses.
- HDMI monitors.
- External TVs and projectors.
- Other compatible USB-C external displays.

Compatibility and performance depend on the Android device, manufacturer software, display hardware, and available system permissions.

Electrochromic dimming is limited to compatible devices and hardware.

🛠️ Building the Project

Android Studio

1. Clone or download this repository.
2. Open the project in Android Studio.
3. Allow Gradle to synchronize.
4. Connect a compatible Android device.
5. Build and install the application.

Command Line

Windows:

gradlew.bat assembleDebug

Linux / macOS:

./gradlew assembleDebug

The generated APK will be located at:

app/build/outputs/apk/debug/app-debug.apk

🧬 Project Origins & Credits

This project is a fork and continuation of the original PortalPad project.

Special thanks to:

Smart-Home-User

Original project:

https://github.com/Smart-Home-User/PortalPad

The original developer created the foundation for external-display management, trackpad controls, Air Mouse functionality, remote controls, application management, and the underlying display architecture.

Portal Pad Theater Dimm builds upon that work with additional development focused on:

- Media-focused functionality.
- Theater-oriented display features.
- Easy-to-use Side Mode.
- Automatic electrochromic dimming on compatible devices.
- GPU color processing.
- Display dimming options.
- Performance monitoring.
- Application-specific display customization.
- Expanded media controls and gestures.

Full credit and recognition go to the original creator for the foundation and inspiration behind this project.

Please visit and support the original repository as well.

📜 License

This project is distributed under the MIT License, following the licensing of the original PortalPad project.

See the "LICENSE" (LICENSE) file for licensing terms and conditions.

---

<p align="center">
  <b>PORTAL PAD THEATER DIMM</b><br>
  A different way to experience your external display.
</p>
