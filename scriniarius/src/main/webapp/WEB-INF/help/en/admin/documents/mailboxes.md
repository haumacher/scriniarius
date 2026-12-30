---
description: The page Mailboxes - having the attachments of e-mails become documents, setting up a mailbox, what is taken and where the mails go afterwards.
order: 30
---

# Mailboxes

Many invoices arrive by e-mail. When a mailbox is set up here, moving a mail into a certain folder of the mailbox is enough: Scriniarius
takes the attachments of the mail, and they arrive in the inbox of an [area](doc:areas), where they are read and filed.

## Setting up a mailbox

1. In your mail program, create a folder for this, such as `Invoices`. Whatever is moved there is handed over.
2. Press *New mailbox*. Enter a *Name* and choose the *Area* the documents are to go to.
3. Enter the *Server (IMAP)*, the *Encryption*, the *Port* and the *Login name*, as your mail provider states them.
4. Enter the *Password*. **It opens the whole mailbox.** If your provider offers app passwords, create one for Scriniarius: you
   can revoke it there at any time, without changing your own password.
5. Press *Test connection*. If the sign-in works, *Folder* offers the folders of the mailbox. Choose yours. You can also choose the
   inbox itself; then every mail that arrives is handed over.
6. Under *Files taken*, choose [which attachments](#files-taken) become documents.
7. Press *Save*.

For a further folder of the same mailbox, such as one for the company with an area of its own, create a further entry with the same
login name. The same folder cannot be chosen twice.

The password is stored encrypted and never shown again. To replace it, press *Edit* and enter the new one. If you change the
server or the login name, the password has to be entered again, too.

**Microsoft 365 and Outlook.com** do not let programs sign in with a password any more. Set up a rule there that forwards
the mails in question to a mailbox with another provider, and set up that one here.

## What happens to the mails

Every few minutes Scriniarius looks into the folder; *Check now* does so at once. The files attached to a mail become
documents, also those of a mail attached to another one. Only files of the
[chosen kinds](#files-taken) are taken. Pictures that belong to the text, such as the logo in a signature, are always left out. A file the area already has is not added a second time.

The mail is then moved to a subfolder, which Scriniarius creates:

- *Processed*: at least one attachment was taken or was already there.
- *Not taken*: there was no attachment that could be taken. Look at these mails yourself; the invoice may be in the text of the mail,
  behind a link, or the attachment is of a kind that is not chosen.

No mail is ever deleted. To have a mail processed again, move it back. Mails in other folders are not touched. The subfolders have
their names in the language you use when you create the entry.

It does not matter who has sent the mail. Only those who have access to the area see the documents.

## Files taken

For each mailbox you choose which attachments are taken, at least one kind:

- *PDF files*
- *Pictures*: JPEG, PNG, GIF, TIFF, WebP, HEIC and BMP
- *Office and text files*, also electronic invoices (XRechnung)
- *Other files*: everything else, such as appointments (`.ics`), ZIP files and drawings. They are
  [kept, but not read](doc:adding#other-files).

At first, the first three are chosen. *Other files* are worth it for a folder you move mails to by hand. If every mail that arrives is
handed over, a lot will come along that nobody needs.

To change this, press *Edit*. It holds for the mails processed afterwards.

## When something goes wrong

*Last checked* says when Scriniarius last looked into the folder, and *Last error* why that failed or why a mail was left
behind. The mails stay in the folder, and Scriniarius tries again, less often after several failures. After you have removed the
cause, press *Check now*.

If *Last error* says that the stored password cannot be read, for example after the installation was moved without its secrets, enter
the password again.

## Deleting a mailbox

Select the entry and press *Delete*. The password is deleted as well. The mails stay with your provider, and the documents stay
here. If you deleted the entry because the password became known, change the password at the provider, too.
