# SpareCam

Turns a spare Android phone into a security camera that sleeps in standby and wakes when you open it from a viewer.

This is **Phase 1**: login, choosing Camera or Viewer, the camera's setup checklist and standby, Camera check, and the viewer's home screen listing your cameras with their status. Live video comes in Phase 2.

## One-time setup (about 20 minutes)

Do these in order. Step 3 must come before step 4.

### 1. Create the Firebase project

1. Go to [console.firebase.google.com](https://console.firebase.google.com) and click **Create a project**.
2. Name it `sparecam`. Turn off Google Analytics (not needed). Click **Create project**.

### 2. Turn on username and password login, and create your account

1. In the left menu: **Build › Authentication › Get started**.
2. **Sign-in method** tab › **Email/Password** › turn on the first switch › **Save**.
3. **Users** tab › **Add user**:
   - Email: your username followed by `@camapp.local`, for example `rohit@camapp.local`
   - Password: anything at least 6 characters long
4. In the app you only type the username (`rohit`) and the password.

To reset a forgotten password later, come back to this Users list, click the three dots next to the user and choose **Reset password** (or delete and re-add the user).

### 3. Create the database

1. **Build › Realtime Database › Create database**.
2. Location: **Singapore (asia-southeast1)**, the closest to India.
3. Choose **Start in locked mode** › **Enable**.
4. Open the **Rules** tab, replace everything with the contents of `database.rules.json` from this repo, and click **Publish**. These rules let only your account read or write anything.

### 4. Register the Android app and get its config file

1. Click the gear next to **Project Overview** › **Project settings**.
2. Under **Your apps**, click the Android icon.
3. Package name: `app.sparecam`. Leave the rest empty. Click **Register app**.
4. Click **Download google-services.json**. Keep this file; you need it in step 6.

(If you created the database after downloading this file, download it again: it must contain the database address.)

### 5. Put the code on GitHub

1. Create a new **private** repository on GitHub, for example `sparecam`.
2. Upload every file in this folder, keeping the folders as they are.
   - The `.github` folder is hidden on a Mac. In Finder press **Cmd + Shift + .** to show it before dragging the files into GitHub's upload page.
   - The file `app/debug.keystore` must be included: it signs every build the same way, so new versions install over old ones.

### 6. Give GitHub the Firebase config

1. In the repository: **Settings › Secrets and variables › Actions › New repository secret**.
2. Name: `GOOGLE_SERVICES_JSON`
3. Value: open `google-services.json` in a text editor, copy everything, paste it here. Click **Add secret**.

### 7. Build the APK

1. Open the repository's **Actions** tab. If asked, click to enable workflows.
2. Choose **Build APK** › **Run workflow** › **Run workflow**. It takes about 5 minutes.
3. After that, every change pushed to `main` builds a new APK by itself.

### 8. Install on the phones

1. On each phone, open the repository's **Releases** page (logged in to GitHub) and tap the newest `SpareCam-<number>.apk`.
2. Android asks to allow installs from your browser: allow it, then tap **Install**. Play Protect may warn that the app is unknown; choose **Install anyway**.

## Testing Phase 1

On the camera phone:

- [ ] Log in, choose **Camera**, name it, finish the four checklist items, tap **Start standby**.
- [ ] A "SpareCam · Standby" notification appears and stays.
- [ ] Swipe the app away from recent apps. The notification stays.
- [ ] Open **⋮ › Camera check** and note which lenses are Available.

On your main phone:

- [ ] Log in, choose **Viewer**. The camera appears on the home screen with its phone model and **Standby**.
- [ ] Turn on airplane mode on the camera phone. Within a few minutes the viewer shows **Offline**.
- [ ] Turn airplane mode off. It goes back to **Standby**.
- [ ] Restart the camera phone. A notification asks you to start standby again; tapping it and opening the app restarts it.

Leave the camera in standby overnight and check it still shows **Standby** in the morning. If it doesn't, the phone's brand is stopping background apps: open the setup checklist from the camera's ⋮ menu and follow **Extra steps for <brand> phones**.

## Project layout

| Path | What it is |
| --- | --- |
| `app/src/main/java/app/sparecam/data` | Login, this phone's settings, the device list in Firebase |
| `app/src/main/java/app/sparecam/camera` | Standby service, restart reminder, lens check |
| `app/src/main/java/app/sparecam/ui` | Screens: login, role, camera screens, viewer screens |
| `.github/workflows/build-apk.yml` | Builds the APK on GitHub and publishes it as a release |
| `database.rules.json` | Firebase database rules (paste into the console) |
