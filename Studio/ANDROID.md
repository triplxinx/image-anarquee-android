# iMAG3 Anarqeə! Studio with Wide Net

This release extends the iMAG3 Next phone-host build and the XXX!NK PHP webspace package. The Android app and desktop or mobile browser use the same Studio interface. The existing Album Intake, Lead Desk, Workdesk, merch, cards and affiliates sections remain available.

## Make a digital or print deliverable

1. Open **Authoring Studio** and choose a JPEG, PNG or WebP up to 45 MiB and 32 megapixels. Album Intake can also open a record with an original or edited copy in Studio. From Lead Desk, use **Compose in Studio** on a pitch. Workdesk offers the same action for a reviewed draft.
2. Pick a format. Compare title-at-top, title-at-bottom and image-only layouts. Adjust the crop, headline, subtitle and color. The preview uses the same rendering instructions as the export.
3. Record the credit and any release notes and confirm permission for the intended use. The **Rights record** is an operator record. Keep your actual releases and agreements with the project.
4. Export a PNG for a digital layout, or a print PDF at 300 DPI. Print PDFs have a centered TrimBox and ⅛ in bleed on every side. Print PDF export requires the selected crop to have at least 300 effective source PPI.
5. **Save local draft** keeps one active draft and its image in this browser or Android app. **Export editable project** includes the source, layout, rights notes and any private buyer details in an `.imag3` file. Open it in another Studio and review permissions again. Keep these editable files private.

| Format | Output |
| --- | --- |
| Square cover | 2400 × 2400 px |
| Vertical story | 1080 × 1920 px |
| Web banner | 2400 × 1000 px |
| Postcard | 6 × 4 in trim |
| Flyer | 8.5 × 11 in trim |
| Poster | 11 × 17 in trim |

The print format is a one-page raster RGB PDF. Confirm the printer's acceptance and color requirements before submitting it. Use the PNG export for a full-resolution raster that includes the bleed area when a print preset is selected.

## Make a licensing offer

Fill in the buyer, project context, intended usage and pitch. **Draft pitch** writes editable copy from the brief without an external service. Review it, then open the private offer desk.

- The Android phone host and the Studio served from the XXX!NK site can preattach a reduced proof. The receiving desk applies its own watermark when it creates the private offer.
- For a separately hosted desk, save the watermarked JPEG and attach it in the receiving editor.
- Review the offer and confirm permission again before creating its expiring link. Buyers can submit a request through that link. You can review the request and revoke access in the owner desk.
- On the hosted Studio, **Queue in XXX!NK archive** forwards a watermarked proof to the archive. Sign in as the owner first. Review visibility in archive admin. The archive can also accept supported images, PDFs, videos and text through its upload form.

The current Studio works on one source image per project. Provider account automation, contract execution, checkout and physical fulfillment are separate workflows.

## Build the Android APK from source

From the repository, run `bash Studio/assemble.sh`, then change to `studio-build/android-source/`. Use Android SDK platform 35, build-tools 35.0.0, JDK 17 or a compatible JDK, and your own signing key.

```bash
export ANDROID_SDK_ROOT=/path/to/android-sdk
export ARCHIVE_KEYSTORE=/path/to/your-keystore.p12
export ARCHIVE_APPLICATION_ID=studio.ellis.archivedesk.authoring
read -rs ARCHIVE_KEY_PASSWORD
export ARCHIVE_KEY_PASSWORD
bash android/build.sh iMAG3-Studio.apk
unset ARCHIVE_KEY_PASSWORD
```

Set `ARCHIVE_KEY_ALIAS` if the signing alias differs from `archive`. The Wide Net preview uses application ID `studio.ellis.archivedesk.authoring` and has separate storage from iMAG3 Next. For an in-place upgrade use the installed app’s application ID and signing identity. If you use a different signer, choose a new ID such as `studio.ellis.archivedesk.authoring.local` for a side-by-side install. Export supported records and editable projects before migration, and copy local media separately. Use the existing private host data and signing key when moving a PHP installation so active offer links can survive.

The 777 Website Studio opens a built-in public site on first launch. You can also import a Webspace ZIP. Large files use the dedicated Files library. Import approved files with **Large files → Import public file**, then enable delivery in the same menu. Public HTTPS requires a separately configured tunnel. Keep private originals and licensing drafts in the app's private tools.

### Experimental 777 hosting build

Use **XXX!NK website & hosting** in the Studio dashboard to visit the hosted site, its Files page, or the on-device 777 host. The two Android hosting controls now use the same action. The local server can start before Termux permission is granted. Public tunnel control uses Termux's existing `777-tunnel` session and token file, and the new package needs its own permission. Stopping local hosting does not unpublish the independently hosted site.

### Acid Anarquee preview

This branch starts in the ACID viewfinder. Pull down **Workspace** for Studio, Ingestion, Opportunity Desk, 777 Hosting and the Termux Workbench. Swipe across the panel buttons for **Effects**, **Lenses**, **Tune** and **Export**, or tap a button. Swipe along the effects strip to audition looks and tap an effect to keep it in one of three ordered slots. Swipe up on **Gallery** to reopen a capture, or tap **Import** to edit an existing local image. Studio, the native editor, Termux Workbench and the 777 workspace show a camera return tile when opened from the HUD. The calibrated scanner and full-screen tools can take over the screen and pause the HUD camera.

Choose a deliverable in **Export** before you shoot. Album cover, flyer, email artwork, documentary still and YouTube thumbnail open as editable compositions. Images remain in private app storage until you export or explicitly hand them off. JPEG/PNG exports support an enhanced interpolation and sharpening pass, capped at 4,800 pixels on the longest edge. Motion effects use a still frame for editing and export. Selecting the card format opens the existing calibration and quality-audit flow. Use **Use in Studio**, **Queue in Ingestion**, or **Process in Termux** to pass the original into another tool.

**Termux activation.** In Termux, enable `allow-external-apps=true` in `~/.termux/termux.properties`, reload settings, and run `termux-setup-storage`. Grant this APK the Termux command permission. In the workbench, install the appropriate dependency packs, select **Create workspace**, then grant the picker access to **Internal storage / Documents / AcidAnarquee**. The Android input picker copies into that shared folder. Jobs, command scripts, Git repositories and configuration live under the private Termux home.

**Media and documents.** The recipe picker supports web-ready H.264/AAC plus a poster, a standalone poster, batch image normalization, document OCR, and cleanup plus OCR. OCR produces searchable English PDFs and text. Jobs run one at a time, with pause, cancel, retry, a per-job log, and Eco or Balanced CPU settings. Large video input is capped at 4 GiB, image batches at 20 inputs and 512 MiB combined, and PDFs at 30 pages. The worker checks free storage and uses a two-hour command limit. Android blocks new jobs below 20% or at severe thermal status. Active Termux jobs use battery and temperature readings when available. The foreground workbench can also request a pause and stop an active job at severe thermal status. After Android stops Termux, reopen the queue and resume. Interrupted jobs can be retried.

**Hosting and revisions.** Start the Android 777 site, then use Termux tunnel actions for the existing `777.xxxink.xyz` route and the token file at `~/.config/777-host/tunnel.token`. The Cloudflare route must point to `http://127.0.0.1:8080`. The workbench can independently install the full bundled PHP site into a private Termux checkout, run it on loopback port 8787, and create local Git revisions of the public source tree. PHP site data stays outside the checkout and document root. This branch does not expose the development PHP server through the public tunnel. The shell and its result receiver are private Android components without a website or WebView shell endpoint.

**Cloud copy.** Configure an rclone remote in full Termux. Explicitly queue a copy of completed output files into `AcidAnarquee/output` on that remote. The job skips temporary files, preserves existing remote files, and does not transfer raw inputs, logs or credentials.

The side-by-side application ID is `studio.ellis.archivedesk.acidanarquee`. Earlier Studio installs keep their own data. A later APK must use the same package ID and signing identity to update this APK in place.
