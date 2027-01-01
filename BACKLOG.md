# Backlog

Notes from testing the debug build on a Samsung Galaxy S26.

## Open feature branches: decide before starting anything else

Each feature is developed on its own branch. Before work starts on another feature or issue, every branch listed here gets a decision: merge it into the work branch, or drop it. Then it is removed from this list.

- `feat/no-support-prompts`: turns off Fossify's donation and rating prompts, and is the first release build, signed with the new release key. Waiting for testing on the phone.

## Fixed, waiting for testing on the phone

- The selection bar shows the count without spaces ("99/2999") and shrinks it only when needed. The call icon is in the overflow menu on phones, and search says "2 messages" (merged).
- The inbox shows its saved copy at once on every refresh and checks the phone's message store in the background, one check at a time. Deleted or archived conversations leave the list at once and do not reappear (inbox option A, tested on the phone and merged).
- The inbox's unread state (bold, the Unread chip, the unread number) leaves out unread messages that are in folders, counted fresh from the phone. A folder list shows a conversation unread only while that folder's own messages are.
- Settings > Filters can export the filter rules to a file and import them again, replacing the current rules after asking.
- APKs are signed with a permanent key kept in the owner's private Google Drive (see FORK.md). The old debug key was lost when the session moved to a new machine, so one reinstall is needed; the rules were carried over with an import file written from screenshots.
- Folders are chips above the inbox (All, Unread, then one per folder in rule order, scrolling sideways). A folder chip shows that folder in place, with its actions and search; a dot marks unread folders; Back returns to All. Folders left the main menu; Spam stays there.
- Rules show "Ignore saved contacts", ticked for new rules and hidden while a rule names its sender; a rule with a sender always applies to that sender.
- The Spam rule is in the Filter rules list, pinned first and not deletable. Every rule has "Never apply to" (numbers or names); the old Spam exemptions moved into the Spam rule. Settings > Filters has Filter rules and Run filters on existing messages. A hint under Spam explains rules until the first one is added.
- Only the "Unread" filter chip is left above the inbox; with it off, every conversation shows.
- A folder's screen has the same search bar and results as the inbox, limited to that folder. Both use one shared search component.
- Each rule has "Delete after" (never, 2 days, 1 week, 2 weeks, 1 month). Running the filters shows how many messages it would delete permanently, including how many are in the inbox, and offers "Apply, don't delete". After any change to the rules, the background check (at most every 6 hours, on app start or when a message arrives) deletes only messages that become too old after that change; older ones need a confirmed run. Messages restored to the inbox are never deleted.
- Search results have "Conversations" and "Messages" headings. The selection bar says "2 messages" in search and "2 / 42" in the conversation lists, and the search menu can archive the selected messages' conversations.
- Message notifications have an Archive button, which marks the conversation read and archives it. It is left out for messages filed in a folder and on phones that cannot archive.
- Archiving is relied on to carry over to other SMS apps, because it is stored in the phone's message store. Apps that are built well are assumed to read it.
- The Spam folder lists conversations instead of single messages, and opening one shows the normal conversation screen with only its spam, instead of a pop-up.
- The main screen shows its saved list straight away on start, and shows a loading indicator while the list is still empty.
- The newest messages in a Spam conversation are no longer hidden behind the navigation buttons.
- Search results can be selected with press and hold (copy, share, delete, select all), acting on the selected messages only.
- Search results stay after rotating the phone.

## Built: Spam as a pinned rule, one rule dialog, folder clean-up

Agreed changes to the design below:

- Spam is stored as a rule like the others, pinned first: it always runs first, cannot be moved or deleted, and its folder is Spam. Existing Spam keywords and settings become this rule.
- One dialog edits every rule, with the same fields: Action ("Move to" a folder, or "Archive", which only the Spam rule offers for now), sender, keywords, "Apply for saved contacts" (per rule, on by default; the Spam rule keeps the old Spam setting) and "Show notifications" (not shown for Spam, which never notifies).
- Settings > Filters: Spam filter rule, Filter rules, Numbers never treated as spam (Spam only), Run filters on existing messages. The separate keyword list screen is no longer used.
- Deleting the last rule for a folder also deletes the folder when it is empty, and says so in the confirmation. A folder with no rules and no messages is removed automatically.

## Filter rules and folders (built)

Agreed design:

- The spam filter stays a separate setting, but works as a rule that always runs first. If it has no keywords, it does not run.
- After Spam, the user's rules run from top to bottom, and the first rule that matches decides the folder. A message that matches no rule goes to the inbox.
- A rule has a sender (a number or sender name, optional), keywords (any one, anywhere, ignoring case, optional) and a folder. It needs at least one of sender or keywords; when both are given, both must match. Spam's exemptions (saved contacts, numbers never filtered) apply only to Spam.
- A rule moves messages to a folder. There is no delete action for rules at first; deleting stays with Spam.
- Each rule has a notification switch, off by default. Spam never notifies.
- Folders appear in the main menu next to Spam. A folder works like Spam: it lists conversations, and opening one shows only that folder's messages, with restore and delete. A conversation can appear in the inbox and in a folder at the same time.
- Settings get a "Spam filter" section (see the proposal below) and a "Filter rules" row that opens the rule list, where rules can be added, edited, deleted and reordered. Running the rules on existing messages shows counts per rule and asks first.
- Under the hood the Spam table becomes a general "message to folder" table, with Spam as a built-in folder. Existing Spam entries are kept.

Build order: rules engine and storage; folders in the main menu and folder views; rules screen; Spam filter section in Settings; then export and import of the whole setup.

## Idea: one exclusions section in the rule dialog

"Never apply to" (numbers) and "Ignore saved contacts" both say whom a rule leaves alone. They might read better as one section, for example "Exclude: saved contacts, and these numbers". Not decided.

## Later: folder and notification details

- Folders cannot be renamed yet. (Deleting is handled: a folder with no rules and no messages is removed automatically.)
- A conversation has one notification. If an inbox message and a message for a notifying rule arrive in the same conversation, tapping the notification opens whichever arrived last.
- Filters never mark messages as read, neither new messages nor when they run on existing ones. A filtered message is marked as read only when you open it: in its folder, or by opening its conversation from the inbox, which marks all its messages read, the filtered ones included. The inbox's unread state (bold, the Unread chip, the unread number) leaves out unread messages that are in folders.

## Decided: no recycle bin

Fossify deprecated its recycle bin in 1.7.0 (#290), and it never covered deleting whole conversations. This fork turns it off: deleting is always permanent, and deleting conversations asks "Delete N conversations permanently?" with an "Archive instead" button. Messages left in the bin by earlier test builds are returned to their conversations on the next start. Fossify's recycle bin code stays in place, switched off, so that merges stay simple; remove our hook points when Fossify removes the feature.

The Spam rule's second action is now "Archive" instead of "Delete": a matching message stays in its conversation, and the conversation is archived. A later message that no filter takes brings the conversation back to the inbox. Rules that deleted before become rules that archive.

## Export and import the whole spam filter setup

At the moment only the keywords can be exported and imported. The exempt numbers, the action (move to Spam or delete) and the "Filter messages from saved contacts" setting are not included, so moving to a new phone means setting them up again by hand.

Proposal: one export file that holds the keywords, the exempt numbers and both settings, and an import that restores all of them. Keep reading the current keywords-only file, so older exports still import.

The Spam list itself cannot usefully move to another phone, because restored messages get new ids. After switching phones, run "Run filter on existing messages" once to rebuild Spam from the keywords. Messages that were restored from Spam on the old phone will be filtered again.

## Proposal: spam filter settings

At the moment, everything about the spam filter is in the menu of the keywords screen: running the filter, the action, the saved-contacts check box and the exempt numbers. The labels are cut off, and the menu mixes actions with settings.

Proposal: move the settings to a "Spam filter" section in the main Settings screen, like the existing sections for notifications, archived messages and the recycle bin. Each row uses a kind of row the Settings screen already has.

| Row | Kind of row | What it does |
|---|---|---|
| Spam keywords | Plain row, like "Manage blocked numbers" | Opens the keyword list. That screen's menu keeps only add, import and export. |
| When a message matches | Row with its current value underneath, like "Font size" | Opens a choice between "Move it to Spam" and "Delete it". |
| Filter messages from saved contacts | Switch, like "Send on enter" | Off by default. |
| Numbers never filtered | Plain row | Opens a list screen like the keyword list, with one number or sender name per row, which can be added, edited and deleted. This replaces the current text box. |
| Run filter on existing messages | Plain row | Works out the counts and asks before applying, as now. |

The section would sit directly below "General", where the blocked numbers and blocked keywords rows are now. "Manage blocked keywords" would move into the new section as "Spam keywords". Changing any of these settings would still offer to run the filter with counts, as it does now.

Alternative: a separate "Spam filter" screen with the same rows, opened from one row in Settings. It keeps the main Settings screen shorter, but adds a screen, and Fossify keeps most settings on the single Settings screen. I suggest the section.

Messages+ also put its spam settings in a section of the main Settings screen.

## Upstream contribution: search results lost on rotation

The fix for search results disappearing after rotation is a Fossify bug, not one from this fork, so it should go to Fossify Messages.

- Branch: `fix/search-rotation` in this fork. It is based on Fossify's `main` and contains only this fix, as one commit (`fix: keep search results after screen rotation`) with a "Fixed" line in `CHANGELOG.md`.
- The same fix is in the work branch as two commits ("Keep search results when the phone rotates" and "Reopen an empty search after rotation too").
- This branch does not contain the fork's `.githooks`, so run gitleaks by hand before pushing to it.

### After Fossify merges a fix for this

The fix is in both this fork's work branch and the upstream branch, so a later merge from Fossify needs this check:

- If Fossify merges the code unchanged, the merge is clean and nothing needs doing. This was tested: merging `fix/search-rotation` into a copy of the work branch brought in only the changelog line, with no conflicts.
- If Fossify changes the code during review, the merge conflicts in `onRestoreInstanceState` in `MainActivity.kt`. Keep Fossify's version and drop ours.
- If Fossify fixes it in Fossify Commons (`MySearchMenu`) instead, it arrives as a Commons version update and Git may not flag anything. Delete our `onRestoreInstanceState` from `MainActivity.kt` after that merge, so the search is not reopened twice.

### Fossify's rules that apply

From Fossify's contribution guide (FossifyOrg/General-Discussion):

- A pull request needs an open issue labelled `help wanted`. Pull requests without one are closed without review.
- Keep it to one focused change, make sure all CI checks pass, and test it well.
- Test UI changes on every theme (Light, Dark, Black & White, System default) and with the largest system font size.
- Prefer conventional commit messages. Most pull requests are squash merged.
- AI-assisted contributions are allowed if they follow the guidelines.

### Steps

1. Reproduce the bug in the latest official Fossify Messages from its releases page, not in this fork. The issue form asks you to confirm this.
2. Open an issue on FossifyOrg/Messages using the text below, and fill in the version, Android version and how it was installed.
3. Wait until a maintainer labels it `help wanted`. If they would rather fix it in Fossify Commons (see "Additional information"), the fix moves there.
4. Test the branch on the phone: search, rotate both ways, keep typing, press back; with each theme and the largest font size.
5. Add the issue number to the `CHANGELOG.md` line in the branch, in Fossify's format (`([#123])` with a link at the bottom of the file), rebase the branch on Fossify's latest `main`, and push.
6. Open the pull request from `fix/search-rotation` to FossifyOrg/Messages `main`, link the issue, and check that CI passes.

### Draft issue text

Title: Search results disappear after rotating the screen

Affected app version: 1.10.2 (fill in the version you reproduced it with)

Affected Android/Custom ROM version: (fill in, for example One UI 8 / Android 16)

Affected device model: Samsung Galaxy S26

How did you install the app: (fill in: GitHub releases, F-Droid or Google Play)

Steps to reproduce the bug:
1. Open the app and tap the search box.
2. Type a word that appears in at least one message, so that results are shown.
3. Rotate the phone.

Expected behavior: The search stays open with the same text, and the results are shown again.

Actual behavior: The text stays in the search box, but the results disappear and the screen asks you to type something to search. Typing more letters does not bring results back. The search only works again after closing it and opening it again.

Additional information: Rotating recreates MainActivity. The search field restores its text, but `MySearchMenu` in Fossify Commons does not save that the search was open (`isSearchOpen` is a plain field). When the restored text triggers `onSearchTextChangedListener`, `searchTextChanged()` returns early because the search counts as closed. I have a small fix in Messages that reopens the search after a restore and runs it again (`onRestoreInstanceState` in MainActivity). I am happy to open a pull request for it, or to fix it in `MySearchMenu` instead if you prefer, since that would cover the other Fossify apps with a search bar.

## Upstream contribution: open the contact from the conversation title

- Branch: `feat/open-contact-from-title` in this fork, based on Fossify's `main`. Two commits: the feature (`feat: open the contact by tapping the conversation title`) and a review fix (`fix: look the contact up off the main thread and ignore repeated taps`), with an "Added" line in `CHANGELOG.md`. Squash them into one commit before opening the pull request.
- The work branch has the same code through merges of this branch, so a later merge from Fossify is clean if Fossify takes it unchanged. If Fossify changes it, keep Fossify's version of `openContactOrDetails` in `ThreadActivity.kt`.
- Related Fossify issue: #702, "Contact icon on touch should open contact (as in Phone)", labelled "feature request" but not "help wanted". Fossify closes pull requests for issues without "help wanted", so ask first.
- Not included: tapping the contact picture in the conversation list (what #702 asks for), because it interferes with selecting conversations by press and hold; and a ripple or other hint that the title can be tapped.

### Steps

1. Test on the phone: a conversation with a saved contact, a private contact from Fossify Contacts, an unsaved number, a group, and the recycle bin (where tapping does nothing). Check every theme and the largest font size.
2. Post the comment below on #702 and wait for a maintainer to label it `help wanted`, or to say how they want it.
3. Squash the branch into one commit, rebase it on Fossify's latest `main`, and add the issue number to the changelog line, for example `([#702])` with a link at the bottom of the file.
4. Open the pull request from `feat/open-contact-from-title` to FossifyOrg/Messages `main` and check that CI passes.

### Draft comment for #702

I would like to work on this. I have a small change that opens the contact when you tap the title of a conversation: for a one-to-one conversation with a saved contact (private contacts from Fossify Contacts included) it opens the contact, and for groups and unsaved numbers it opens the conversation details, where each participant can be opened. At the moment the contact can only be reached through Menu > Conversation details.

It does not yet cover tapping the contact picture in the conversation list, which is what this issue asks for. That one needs a decision about how it should behave while conversations are being selected with press and hold. Would you accept a pull request for the title first, and should the picture be part of it?

## Roadmap: inbox option B (to consider)

Make the inbox change its list directly (remove on delete or archive, clear bold on read, reload one conversation on a new message) and read the whole message store only on app start and on return to the foreground. Faster, and it saves battery, because today every refresh still reads the whole store in the background. Before deciding, build a full prototype on its own branch and review how many upstream files and refresh senders it changes, to judge how maintainable it is.

## Leftovers from Fossify Commons

- Customize colors and Manage blocked numbers can still show the "fake version" warning, about once in 50 times. Both screens belong to Fossify Commons and bypass the fork's workaround, so this needs a changed copy of the library.
- Changing the app icon color shows an error and does nothing, because Fossify Commons expects the package name to match the code's. Hide the option or fix it.
