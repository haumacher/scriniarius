---
description: Dossiers and documents as folders and files on your computer - connecting the file manager, what adding, moving, renaming and deleting do, and the names of the files.
order: 120
---

# File manager

The file manager of your computer can show your dossiers as folders and your documents as files. You can open them there and, if you
wish, sort them.

## Connecting

1. On the page *Dossiers*, choose *Open in the file manager* in the menu *More* above the dossiers.
2. Press *Token for reading* if you only want to look, or *Token for changing* if you also want to add and move files. A token
   is a password made for this purpose. It is shown **only once**, so leave the dialog open for now.
3. Connect your computer to the address shown:
   - **Windows:** in the Explorer, "Map network drive"
   - **macOS:** in the Finder, "Connect to Server"
   - **Linux:** in the file manager, "Other locations", with the second address
   - **Android (RSAF):** force-stop the app after every change to the connection, or it keeps using the old one.
4. Sign in with the *Login name* shown and the token as password.

You see the folders *Dossiers* and *Inbox*. If you have access to several [areas](doc:areas), you see a folder for each area, and these two
folders in it.

## What happens when you change something

You need a token for changing.

| What you do | What happens |
|---|---|
| Put a [file](doc:adding#uploading), such as a PDF file, a picture or a Word file, into *Inbox* | It is read and [filed](doc:filing). It then disappears from the folder and is found in its dossier. |
| Put a file into a dossier | It becomes a document of this dossier. It is read, but stays where you put it. |
| Put a [file that cannot be read](doc:adding#other-files) there | It stays unchanged where you put it, also in *Inbox*. |
| Move a document to another dossier | It changes the dossier. |
| Move a document to *Inbox* | It leaves its dossiers and is filed anew. |
| Copy a document into a dossier | It is then in both dossiers. It is still one document, not two. Within the same dossier this is refused, since the archive holds each document only once. |
| Rename a document | Its title changes, and [its date](#renaming) if the new name begins with another one. A name with another ending, such as `.bak` instead of `.pdf`, [changes nothing](#temporary-files-and-backups). |
| Create or rename a folder | You create or rename a dossier. |
| Delete a document | If it is in other dossiers too, it only leaves this one. In its last dossier or in *Inbox* it is deleted. You can [restore](doc:documents#restoring) it in the application for 90 days, then it is deleted for good. A [statement](doc:statements#deleting-a-statement) whose payments are booked can only be deleted in the application. |
| Delete a folder | Works only with an empty dossier. |

Of a Word file, other [office and text files](doc:adding#office-and-text-files) and an [XRechnung](doc:adding#electronic-invoices), you see the PDF file that was made of it. Until
that is there, and if none could be made, you see the original. If you save such a file again under its old name, the new file
replaces the original, and the document is read again. A PDF file in its place removes the original.

Early on Sunday morning, at three o'clock, the application is not available for a few minutes. If you get an error then, try again
a little later. Your administrator may have chosen another time.

Nothing can be moved to another area here. Use *Move to another area* at the [document](doc:areas#moving-a-document) instead.

## The names of the files

At first, a file is called like this: `2026-11-27 Electricity bill.pdf`. With the date in front, a folder is in the order of time.
To change this, choose *File names* in the menu *More* above the dossiers. In the *Pattern*, the words in braces are replaced:

| Placeholder | Becomes |
|---|---|
| `{date}` | the date of the document |
| `{title}` | the title |
| `{correspondent}` | the sender |
| `{kind}` | the [kind](doc:filing#what-happens-by-itself), such as "Invoice", in your language |

What a document does not have is left out: without a date, the file is called `Electricity bill.pdf`. A new file has a
date if [its name begins with one](doc:adding#a-date-in-the-file-name), otherwise once it has been read.

*Example* shows the result at once. The pattern applies to you only; other users keep theirs. A file you get with *Download* at a
[document](doc:documents) is named by it, too.

If you save a file under a name that is in the folder already, it depends on the folder:

- In a dossier, it replaces the one that is there. So you can open a file, change it and save it.
- In *Inbox*, nothing is ever replaced. The new file becomes a document of its own, and the older one is now called
  `Statement (2).pdf` there, for example. If the area already has exactly this file, nothing happens. So edit a file only once it is in a
  dossier: in *Inbox*, there is one more document each time you save.

### Renaming

If your pattern begins with `{date}`, as it does at first, the date in front of the name belongs to the document: if you rename
`2026-12-24 Site plan.dwg` to `2026-12-25 Site plan.dwg`, the date changes and the title stays. If you leave the date out, only the title
changes. With any other pattern, renaming changes the title only.

## Working on a file from several devices

A password database, a spreadsheet or any other file that you change again and again can lie in the archive once, and
the programs of all your devices open and save it there.

1. Put the file into a dossier.
2. In the program, open the file by its WebDAV address: the address shown in *Open in the file manager*, followed by the
   folders and the name of the file. A program that knows no such addresses opens it in the connected folder.
3. Use a *Token for changing* of its own for each device. If a device gets lost, you revoke only that one.

If two devices change the file at the same time, a program that checks for changes before it saves is told that the file
was changed meanwhile, and nothing is overwritten. It then usually offers to open the new version or to put both
together. A tag or a note you enter in the application is no such change. A program that locks the file while it works
keeps the others from saving it; they can still read it. If the device is gone, its lock ends after ten minutes. A lock
does not hold in the application: a document can still be changed there.

A program that neither checks nor locks can overwrite what another device has saved. If you are not sure, close the file
on one device before you change it on the other.

### Temporary files and backups

Many programs save in several steps, with a temporary file or a backup beside the file. The document survives this: it
gets the new content and keeps its title, its dossiers, tags and notes. This has effects that you may notice:

- A file whose name ends in `.tmp` or begins with `~` or a dot **does not stay**. Only you see it, and it disappears one
  hour after its last use. It becomes a document once you give it another name.
- If you give a document a name with another ending, such as `Passwords.bak` instead of `Passwords.kdbx`, this is a
  backup: only you see it, for one hour. The document itself stays unchanged. In your folder it is missing until you
  save a file under its old name or give the backup that name again, and after an hour at the latest it is back.
- If you delete a document while there is such a file of yours in the same folder, it disappears from your folder at
  once, but is deleted only after one minute. If somebody changes it within this minute, it stays.

There is room for 500 MB of such files for each user.

## Ending the connection

Open the menu with your name at the top right, then *Settings*, and there *Connected applications*. Select the entry *File manager*
and press *Revoke*.
