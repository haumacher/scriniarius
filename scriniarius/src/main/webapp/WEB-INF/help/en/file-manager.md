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
| Rename a document | Its title changes, and [its date](#renaming) if the new name begins with another one. |
| Create or rename a folder | You create or rename a dossier. |
| Delete a document | If it is in other dossiers too, it only leaves this one. In its last dossier or in *Inbox* it is deleted. You can [restore](doc:documents#restoring) it in the application. |
| Delete a folder | Works only with an empty dossier. |

Of a Word file, other [office and text files](doc:adding#office-and-text-files) and an [XRechnung](doc:adding#electronic-invoices), you see the PDF file that was made of it. Until
that is there, and if none could be made, you see the original. If you save such a file again under its old name, the new file
replaces the original, and the document is read again. A PDF file in its place removes the original.

Nothing can be moved to another area here. Use *Move to another area* at the [document](doc:areas#moving-a-document) instead.

## The names of the files

At first, a file is called like this: `2026-11-27 Electricity bill.pdf`. With the date in front, a folder is in the order of time.
To change this, choose *File names* in the menu *More* above the dossiers. In the *Pattern*, the words in braces are replaced:

| Placeholder | Becomes |
|---|---|
| `{date}` | the date of the document |
| `{title}` | the title |
| `{correspondent}` | the sender |
| `{kind}` | the kind, such as "Invoice" |

What a document does not have is left out: without a date, the file is called `Electricity bill.pdf`. A new file has a
date if [its name begins with one](doc:adding#a-date-in-the-file-name), otherwise once it has been read. If you save a file under a name that is in the folder already, it replaces the one that is there.

*Example* shows the result at once. The pattern applies to you only; other users keep theirs. A file you get with *Download* at a
[document](doc:documents) is named by it, too.

### Renaming

If your pattern begins with `{date}`, as it does at first, the date in front of the name belongs to the document: if you rename
`2026-12-24 Site plan.dwg` to `2026-12-25 Site plan.dwg`, the date changes and the title stays. If you leave the date out, only the title
changes. With any other pattern, renaming changes the title only.

## Ending the connection

Open the menu with your name at the top right, then *Settings*, and there *Connected applications*. Select the entry *File manager*
and press *Revoke*.
