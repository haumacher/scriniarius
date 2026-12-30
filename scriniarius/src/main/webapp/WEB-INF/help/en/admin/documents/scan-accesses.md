---
description: The page Scan accesses - letting a scanner send its scans by itself over SFTP, what to enter at the scanner, and deleting an access.
order: 40
---

# Scan accesses

Many office scanners can store a scan on an SFTP server at the press of a button. With a scan access, such a scanner sends its scans to
Scriniarius. They arrive in the inbox of an [area](doc:areas) and are filed there. The page is there only if a port for this
is set for the installation.

## Setting up a scanner

1. Press *New access*. Enter a *Name*, such as `scan-family`. The scanner signs in with it, and it cannot be changed later.
2. Choose the *Area* the scans are to go to.
3. Under *Signs in with*, choose *Password*. If your scanner has a key of its own, choose *Public key* and paste the public key
   of the scanner.
4. Press *Create*. With *Password*, a dialog shows what to enter at the scanner: *Host*, *Port*, *Login name* and *Password*. Copy the
   password now: it is **not shown again**.
5. Enter this at the scanner as the target of its scans. Any folder will do. As file type, choose PDF.

If the scanner has several buttons, create an access for each area: one button for the family, one for the company.

Everything but the password can be read here at any time when you select the access. If the scanner asks for the key of the
server, download it under *Public keys of the server*. *Last used* shows whether the scanner gets through.

## What the scanner can do

It can add [files](doc:adding#uploading), nothing else. It can neither read, change nor delete documents. Only those who have access to
the area see the scans.

## Deleting an access

If the scanner is given away or the password is lost, select the access and press *Delete*. After a confirmation, the scanner can store
nothing more. What it has sent stays. For a new password, create a new access.
