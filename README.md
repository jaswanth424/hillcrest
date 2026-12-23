# Lotto Group 6/49 — Android and web apps

A native Android app (Kotlin + Jetpack Compose) and a web app, both on the same Firebase backend,
built from `LotteryWin649.docx`. They manage a group of people who play **Lotto 6/49** and
**Lotto Max** together: user
registration and approval, groups, the history of winning numbers, generating unique
combinations, publishing them with push notifications, and an audit trail.

Both apps use the same Firebase project (`lottogroup649-76726`), the same Firestore data and the
same security rules. A user can sign in on either one and sees the same groups and numbers.

> The document asked for one cross-platform codebase (Android + iOS). This machine has no Flutter
> SDK, so this is a native **Android** app plus a web app that also works in phone browsers,
> iPhone included. The Firebase backend (rules, Cloud Functions, data model) doesn't depend on
> the platform.

## Web app (`web/`)

Plain HTML, CSS and JavaScript with the Firebase JS SDK loaded from Google's CDN. There's no build
step. It has every screen the Android app has: sign-in and register, waiting for approval, home,
users and approvals, roles and trusted-user permissions, groups, winning numbers history,
generate & publish, the review round (change and lock in your numbers), published numbers, deleting
a round, SplitBill, and the audit trail.

| File | Purpose |
|---|---|
| `web/public/index.html`, `styles.css` | Page shell and styling |
| `web/public/js/config.js` | Firebase web config and the first admin's e-mail |
| `web/public/js/generator.js` | Number engine; same rules and combination keys as `NumberGenerator.kt` |
| `web/public/js/app.js` | Screens, routing, Firestore reads and writes |
| `web/test/generator.test.mjs` | Generator tests: `node --test web/test` |

Run it locally (open <http://localhost:5173>):
```powershell
python -m http.server 5173 --bind 127.0.0.1 --directory web/public
```

Put it online with Firebase Hosting (free on the Spark plan). `firebase.json` and `.firebaserc`
already point at the project:
```powershell
npm install -g firebase-tools
```
```powershell
firebase login
```
```powershell
firebase deploy --only hosting
```
It's live at **https://lottogroup649-76726.web.app** (also `https://lottogroup649-76726.firebaseapp.com`).
To publish changes, run the deploy command again and bump the `?v=` number in `index.html` so
browsers load the new files.

### "Your numbers" notifications
When the admin sends a round for review, publishes the final numbers, or releases a member's lock,
each member gets a notification **showing their own numbers** (for example
"Your numbers for Hillcrest — 04 12 24 37 41 44"). Tapping it opens that publication.
- **Android:** instantly while the app is open; when it's closed, a background check runs about
  every 15 minutes (Android may wait longer to save battery). With Cloud Functions deployed (Blaze
  plan) the notification arrives instantly even when the app is closed.
- **Web:** tap **Turn on notifications** on the Lottery page. The browser then shows the notification while the
  site is open in any tab (a background tab is enough).

No notifications are stored in Firebase; a push that can't be delivered expires after 3 days.

## What's in it

### Home: Lottery and SplitBill

Home is a pickleball court with one app on each side of the net, and a **Next up** list of what is
waiting for you (numbers to lock in, payments to check, people to approve). **Lottery** opens everything about Lotto 6/49 and Lotto Max. **SplitBill**
(formerly the separate "Bean Split" app) splits a coffee shop bill. Both use the same sign-in, users
and approvals.

### SplitBill

1. The person who paid taps **New split**, scans the receipt (read on the device, the photo is never
   uploaded) or types the details, and picks friends: anyone approved in the app, or a typed-in name
   for someone without an account.
2. The split shows a QR code and a 6-character code. Friends join under **Join with code**. Someone who
   opens the link without being signed in signs in first and then lands on the split.
3. The payer taps **Finalize split**. Shares are equal and the payer takes any extra cents.
4. Friends tap **Settled up**; the payer taps **Accept** or **Not received**. Messages and the count on
   the SplitBill button appear while the app is open.

**Find coffee shops near me** on New split lists coffee shops within 100 metres, nearest first, and fills in
the name and address of the one you tap; **Look within 500 metres** widens the search. The shops come from
OpenStreetMap through the free [Photon](https://photon.komoot.io) search (no key or billing), so some may be
missing. Your location is asked for on the first tap, sent to Photon for that search only, and not saved by the app.

The payer can also mark someone as paid, undo, reopen a split nobody has paid yet, or delete it.

### Lotto 6/49 and Lotto Max
Each round of numbers is for one lottery, chosen on **Generate numbers** (step 1):

| | Lotto 6/49 | Lotto Max |
|---|---|---|
| Numbers per line | 6 from 1–49 | 7 from 1–52 |
| Groups with no shared numbers at all | up to 8 members | up to 7 members |
| Draws | Wednesday and Saturday | Tuesday and Friday |
| Extra results kept | Gold Ball, Encore | Encore, MAXMILLIONS sets (optional) |

Every rule is the same for both: unique combinations, never a past winning combination (for Lotto Max
that includes MAXMILLIONS sets) or one from an earlier final round, the review round, lock-in and
final publication. Publications show which lottery they're for, and so do the notifications
("Your numbers for Hillcrest · Lotto Max"). **Past winning numbers** has a Lotto 6/49 / Lotto Max
choice at the top; adding a draw, scanning a photo and importing a CSV all work for the lottery chosen
there. Everything saved before Lotto Max was added counts as Lotto 6/49.

A Lotto Max play has 4 lines, but only the first is chosen by the player (the other 3 are Quick
Picks), so the app gives each member that one chosen line.

| Requirement (doc section) | Where |
|---|---|
| Roles: Admin / Trusted / Guest, registration → pending → approve/reject (2, 3) | `ui/AdminScreens.kt` → Users, `firestore.rules` |
| Trusted-user permissions set by the admin (2.2) | User detail → *Trusted-user permissions* |
| Groups: create, name, add/remove approved members, several groups (4) | Lottery groups |
| Winning numbers: date, 6 numbers, bonus, Golden Ball `XXXXXXXX-XX`, 7-digit Encore (5) | Past winning numbers |
| Number generation rules 1–5 and the clarifications in section 12 | `domain/NumberGenerator.kt` (unit-tested) |
| Review round → lock-in → final publication, history, view per member (7, 9) | Generate numbers, Publication detail |
| Push to group members only, after the publication is saved; tap opens it (8, 10) | `functions/index.js`, `push/LottoMessagingService.kt` |
| Audit trail (9) | Audit trail screen, `auditLog` collection |

### Look: app icon and court banner
Both apps use the pickleball-court icon (a green court with a "49" ball on blue) as the Android
launcher icon and the website's tab icon, and a blue top bar with "Lotto Group 6/49 /
Hillcrest Pickleball". Every page uses the court's colours and Sofia Sans type
(bundled in the Android app with its licence, loaded from Google Fonts on the website). Lime means
done; an outline means still waiting. **Your numbers** shows your own numbers large and everyone
else's small below; an admin taps a name to lock in for that person or release their lock. The
sign-in page shows a court banner: four players in a game and two
more waiting on the "NEXT UP" bench. Computers get a wide banner; phones and the Android app get a
compact one that still shows all six players. Source drawings and earlier options are in
`design/icons/` and `design/banner/`; the files the apps use are `web/public/img/` and
`app/src/main/res/drawable-nodpi/court_banner.png` + `drawable/ic_launcher_foreground.xml`.

### Adding winning draws from a photo
On **Add winning draw**, an admin can scan a photo of the results (the OLG app, olg.ca, or a
screenshot) instead of typing. The text is read **on the device**, so the photo is never uploaded
or saved, and the form is filled in for the admin to check before saving:
- **Android:** Take photo / Choose photo. Google ML Kit text recognition, with the model bundled in
  the app (`domain/DrawParser.kt`). A camera photo is a temporary file deleted right after reading.
- **Web:** Choose photo (phones also offer the camera). Tesseract.js runs in the browser and loads
  about 10 MB from jsDelivr the first time (`js/drawparser.js`). The rings around the balls are
  erased before reading so the numbers come out cleanly.

The parser reads the date, the 6 numbers (only below the date, so tiles like "Ontario 49" are
ignored), the bonus (after "+" or next to "Bonus"), the Gold Ball and the Encore. Anything it
can't read is left for the admin to type. Manual entry works as before.

### Every Lotto 6/49 draw since 1982
**Past winning numbers** lists every Lotto 6/49 draw since June 12, 1982, one year at a time. The list
comes with both apps as one file (`web/public/data/lotto649-history.csv`, 4,478 draws up to December 19,
2026), so it doesn't use the free plan's daily Firestore reads. None of these combinations are generated,
and members are warned if they pick one. Newer draws are added by an admin as before. When an admin opens
a built-in draw and saves it, the saved one replaces it. Gold Ball and Encore are blank where they aren't
known (the Gold Ball started in 2022).

### Importing past draws from a CSV file
On **Past winning numbers**, an admin can choose **Import CSV** to add many past draws at once.
One draw per line, 10 columns (a header line is optional). The import is for the lottery chosen at
the top of the page:

```
Lotto 6/49:  drawDate,n1,n2,n3,n4,n5,n6,bonus,goldenBall,encore
             2026-12-09,04,12,24,37,41,44,01,50958596-01,8013687
Lotto Max:   drawDate,n1,n2,n3,n4,n5,n6,n7,bonus,encore
             2026-12-11,03,09,17,25,31,44,50,12,8013687
```

Gold Ball and Encore may be left blank. MAXMILLIONS sets aren't part of the CSV; add them on the draw's page.

The file is read on the device. The app shows how many draws are new, how many are already in the list
(skipped) and which lines have problems (skipped, with the reason), and saves only after the admin
taps **Import**. Rules are the same as typing a draw by hand. `data/lotto649-olg-2025-12-03_to_2026-12-09.csv`
holds every draw OLG's past-results page offered (its last 12 months: 107 draws).

### Matched numbers
Final numbers are compared with the winning numbers of their own draw: the first draw of that lottery
after the day they were published (6/49: Wednesday and Saturday, Lotto Max: Tuesday and Friday, Toronto
dates). Numbers that were drawn turn orange and jump once a second, five times, each time the page opens.
A draw on the publishing day itself doesn't count. Until an admin adds that draw under **Past winning
numbers**, nothing is coloured. The bonus number is shown but not coloured. **Published numbers** has a
Lotto 6/49 tab and a Lotto Max tab.

### Who can see past winning numbers
Every approved user (admin, trusted or guest) can open **Past winning numbers**. Only admins
can add, edit or import draws.

### One device at a time
Each account can be signed in on one device at a time. Signing in on a new phone or browser signs
the account out everywhere else; that device then shows "You were signed out — your account signed
in on another device." Phones that are off or offline sign out when they next connect.

### Removing a user permanently
After revoking a user's access, an admin can open the user and choose **Delete user permanently**.
Their profile is deleted, they leave every group, and a `removedUsers` record stops them signing in
or registering again with the same account. Their numbers in past publications stay in the history.
If the Cloud Functions are deployed (Blaze plan), `deleteRemovedUserAccount` also deletes their
sign-in account. Without it, delete it by hand in **Authentication → Users** if you want it gone.

### Review round and final publication
1. The admin generates combinations for a group, reviews them, and **sends them to the members**
   (publication status `open`).
2. Each member can **change their numbers as often as they like**, picking any 6 numbers. Every
   change is visible to the rest of the group straight away.
3. Each member then **locks in** their numbers, changed or not. After that they can't change them.
4. An admin can **release** a member's lock so they can change again, or lock in on a member's behalf.
5. When every member has locked in, the admin clicks **Publish final numbers** (status
   `final`). Nobody can change them after that.

A member can pick any 6 numbers, as long as no other member of the round has the same
combination. If the combination was in an earlier final publication or a previous draw, the app
warns them and asks them to confirm before saving it (the audit trail records that they did).
The admin's generated numbers still always avoid past and published combinations.

### Accessibility (web app)
Dialogs can be used with the keyboard alone (focus moves into them, Tab stays inside, Escape closes them).
Chosen numbers in the picker are announced as selected. Each page sets the browser tab title and moves focus
to its heading, so screen readers announce the new page. A "Skip to content" link appears on the first Tab.
Animations stop when the device asks for reduced motion.

The Android app works with TalkBack: each page is announced, titles are headings, picker numbers are read as
checked or not checked, and a row of numbers is read as one line. Numbers stay inside their circles at large font sizes.

### Deleting a round
An admin can open a round and choose **Delete this round** (in review or final), for example after a
test. It disappears for everyone and can't be brought back. The combinations of a final round are
released, so they can be generated again, unless another final round also has them or they were drawn
in the past. The audit trail keeps who deleted it and everyone's numbers.

### How "never reuse a combination" is enforced
Every combination in a final publication is stored as a document `usedCombos/{01-08-15-22-30-41}`.
The security rules allow **creating** these documents but never overwriting them, and
they're written in the same atomic batch that finalizes the publication. So if two admins finalize
rounds containing the same combination at the same moment, the second one fails instead of reusing
it. A combination a member knowingly reused is already in `usedCombos`, so finalizing skips it.
The generator also loads all `usedCombos` and all winning combinations and excludes them. If it
cannot find enough eligible combinations it stops and shows a message to the admin.

Groups of up to 8 members get completely non-overlapping numbers (8 × 6 = 48 ≤ 49). Groups of 9
or more are dealt from shuffled decks of 49 balls, 8 members per deck, so numbers repeat as little
as possible but each combination is still unique.

## Setup (one time)

1. **Create a Firebase project** at <https://console.firebase.google.com>.
2. **Add an Android app** with package name `com.lottogroup.app649`. Download
   `google-services.json` and put it in `app/`. (Without it the app builds but shows a
   *Firebase not configured* screen.)
3. **Authentication** → Sign-in method → enable **Email/Password**.
4. **Firestore Database** → create a database (production mode).
5. **Choose the first admin's e-mail** and put it in two places:
   - `gradle.properties` → `ADMIN_EMAIL=...`
   - `firestore.rules` → `function isBootstrapAdmin()`
   
   When someone registers with that address they become an approved Admin right away. Every
   other registration is a pending guest. An admin can make other users admins.
6. **Deploy the rules and the push function** (needs Node.js and the Firebase CLI; Cloud Functions
   need the Blaze pay-as-you-go plan, and these small functions stay within the free quota):
   ```powershell
   npm install -g firebase-tools
   ```
   ```powershell
   firebase login
   ```
   ```powershell
   firebase use --add
   ```
   ```powershell
   cd functions; npm install; cd ..
   ```
   ```powershell
   firebase deploy --only "firestore:rules,functions"
   ```
   Without the functions everything works except the push notifications. Members still see new
   numbers live when they open the app.

## Build & run

Open the folder in Android Studio and press Run, or from a terminal:
```powershell
.\gradlew.bat assembleDebug
```
The APK is written to `app\build\outputs\apk\debug\app-debug.apk`. Run the generator tests with:
```powershell
.\gradlew.bat testDebugUnitTest
```

## Local demo (nothing live is touched)

```powershell
node tools/demo/run.mjs
```

Starts the Firebase emulators on this PC with made-up people and serves the web app at
http://localhost:5180. A yellow-button bar signs in as any of them; open http://127.0.0.1:5180 in a
second tab to be two people at once. All demo data disappears when it stops. Accounts are in
`tools/demo/accounts.json`. For Android, `.\gradlew.bat assembleDemo` builds a separate
**Lotto Demo** app that talks only to this local demo (from the Android emulator).

Rules tests: `npm install` once and then `npm test` in `tests/rules` (needs Java 21+).

## Firestore collections

| Collection | Contents |
|---|---|
| `users/{uid}` | name, email, phone, role (`admin`/`trusted`/`guest`), status (`pending`/`approved`/`rejected`), permissions, fcmTokens |
| `groups/{id}` | name, memberIds, memberNames |
| `winningNumbers/{id}` | lottery (`649` / `max`; missing = 6/49), drawDate, numbers, bonus, goldenBall (6/49), encore, maxMillions (Lotto Max: keys like `01-05-…`) |
| `publications/{id}` | lottery (`649` / `max`; missing = 6/49), groupId, groupName, createdAt, adminUid/adminName, memberIds, assignments (per member: numbers, originalNumbers, modified, modCount, lockedIn), status (`open` / `final`), finalizedAt/finalizedByName |
| `removedUsers/{uid}` | users an admin deleted permanently; stops them registering again with that account |
| `usedCombos/{key}` | every combination in a final publication; deleted only together with its round |
| `auditLog/{id}` | action, by, time, details |

## Notes
- Before saving a member's changed numbers, the app checks that they don't match another
  member's combination, and warns if it was published or drawn before. The security rules make
  sure the round is still open and the member hasn't locked in.
- Excluding past winning combinations does not change the odds of any future draw. The app
  treats it as a number-management rule, not a winning strategy, and says so in the app.
