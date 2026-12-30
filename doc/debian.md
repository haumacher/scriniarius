# The Debian package

Scriniarius installs on Debian 13 (trixie) or newer, and on Ubuntu 24.04, as the package `scriniarius`. It
runs the war in the distribution's Tomcat 10 (`tomcat10`, Jakarta EE 10) on Java 21
(`java21-runtime-headless`, which TopLogic 8 requires; Debian 12 has no Java 21 of its own) and keeps
its data in an H2 database under `/var/lib/scriniarius`. The packaging follows those of E-Home
and Finanzen (`haumacher/ehome`, `haumacher/finanzen`).

## Installing

GitHub Pages serves a signed apt repository at <https://haumacher.github.io/scriniarius/> with one
suite, `stable`: the newest two releases.

```bash
sudo curl -fsSLo /usr/share/keyrings/scriniarius-archive-keyring.gpg https://haumacher.github.io/scriniarius/scriniarius-archive-keyring.gpg
echo "deb [signed-by=/usr/share/keyrings/scriniarius-archive-keyring.gpg] https://haumacher.github.io/scriniarius stable main" \
  | sudo tee /etc/apt/sources.list.d/scriniarius.list
sudo apt update && sudo apt install scriniarius
sudo grep 'Initial password' /var/log/scriniarius/scriniarius.log   # after the first start, about a minute
```

A downloaded package (a release asset, or the artifact `scriniarius-deb` of a workflow run) installs
with `sudo apt install ./scriniarius_<version>_all.deb`.

The app is at `http://<host>:8080/scriniarius/view/`. Log in as `root` with the password in the log: the
engine generates it when the first start creates the database (about a minute) and writes it to
`/var/log/scriniarius/scriniarius.log`, once. There is no default password. Change it in the application
afterwards.

**The package never restarts Tomcat**, neither at the installation nor at an upgrade, a change of
the settings or the removal: other applications of the same Tomcat keep running. The app is deployed
by putting its context descriptor, a link to `/etc/scriniarius/context.xml`, into the directory
Tomcat watches (`autoDeploy`, Debian's default) and undeployed by taking the link away. And
**nothing of Scriniarius reaches the JVM**: its settings are JNDI entries of its own context
(`java:comp/env/tl/<name>`, which TopLogic reads before system properties and environment
variables), never environment variables of Tomcat, which every other TopLogic application of the
same JVM would read as well.

`tomcat10.service` runs with `ProtectSystem=strict`: the package's drop-in grants `/var/lib/scriniarius`
and `/var/log/scriniarius` from Tomcat's next start (the log directory optional, so that a missing one
never keeps Tomcat from starting), and a Tomcat that runs already gets each directory it cannot write
bound into its namespace with `systemctl bind tomcat10 <directory>` (systemd 248 or newer; Debian 13
has 257). Where that is not possible for one of the two, the package installs without deploying and
says what to do (restart Tomcat when it suits, then `dpkg-reconfigure scriniarius`). Scriniarius shares the
heap with the other applications of the Tomcat; sizing it is the administrator's choice (`JAVA_OPTS`
in `/etc/default/tomcat10`, effective at Tomcat's next start). Tomcat runs on the system's default
Java (`/usr/lib/jvm/default-java`), which need not be the one `java -version` names in a shell. Where that
is not Java 21, set `JAVA_HOME` there. The package looks at the Java Tomcat runs on: with an older one it
installs without deploying and says so.

## Configuration, data and logs

| Path | What |
| --- | --- |
| `/usr/share/scriniarius/scriniarius.war` | The app. |
| `/etc/scriniarius/context.xml` | The settings: Tomcat's context `/scriniarius` with one `<Environment name="tl/...">` entry per setting and the valve of the reverse proxy. A conffile of the package (`root:root`, mode 0644), so it holds no secrets. |
| `/etc/tomcat10/Catalina/localhost/scriniarius.xml` | A symbolic link to it, created by `postinst`. The link deploys the app. |
| `/usr/lib/systemd/system/tomcat10.service.d/scriniarius.conf` | Write access to the data and the log from Tomcat's next start (`ReadWritePaths`); nothing else. |
| `/var/lib/scriniarius` | The data (owner `tomcat`, mode 0750): the database `h2.mv.db`, the files of larger documents (`var/blobs/`; small ones are in the database), the search index (`var/tl-search/`), the backups (`var/backup/`, see [Backups](#backups)), the keys of the SFTP server (`sftp/`, if it is switched on). |
| `/var/lib/scriniarius/secrets` | The secrets, one file per secret named as it (owner `tomcat`, mode 0600, the directory 0700; `tl_secrets_dir`): those set on the page *Administration › System › Secrets*, used from the next request on, and `h2_passwd`, if the [database has a password](#database-and-secrets). |
| `/var/lib/scriniarius/autoconf` | What an administrator saves in the UI: the services changed in the service editor (`*.config.xml`) and the variables of the page *Configuration and environment* (`variables.properties`), owner `tomcat`, mode 0750. Set as `tl_autoconf_dir` in `context.xml`. Loaded after the configuration of the war, so it survives an upgrade and `dpkg-reconfigure`, and stays at a purge. |
| `/var/log/scriniarius` | The logs of the app (owner `tomcat`, group `adm`, mode 2750 as Tomcat's own logs), see below. |

To change a setting, edit `/etc/scriniarius/context.xml`: every setting is there as a complete entry, most of
them commented out with the default. Remove the comment marks and set the value. **Saving the file
deploys the app again**, Tomcat keeps running; no further command is needed. (A file that is not
well-formed takes the app down until it is corrected; Tomcat's log says why.) A setting there wins over the same one in the UI,
which then cannot change it. Services and the variables without an entry are set in the UI.

### Language models

Filing needs a language model. The key of a provider the engine knows (Anthropic, OpenAI, Mistral, xAI) is
set as a secret in *Administration › System › Secrets*; any other provider, such as a server of your own, is
added in *Administration › System › Services*, service *LLM provider*. Without a key, or with one the
provider refuses, the documents are stored and wait. The inbox says that the language model does not answer,
and shows administrators the reason and the button *Set up language model*, which leads to the secrets. Once
the key is right, the documents are read by themselves, at once with *Resume* in the inbox. An area without
documents says before the first one that no language model is set up, with the same button. Scanned
documents need a model that reads images; with another one, their filing fails with a message that says so.

The search works on words. The search by meaning needs an embedding model, which the package does not
contain: download it in *Administration › System › Services*, service *Search index*, with the command
*Download embedding model*. The files come from Hugging Face and are kept in
`/var/lib/scriniarius/var/models`. For a server without access to the internet, the log names the directory
the files belong into.

### Mail, forgotten passwords and e-mail codes

Without a mail server Scriniarius sends no mail, and the login page has neither *Forgot password?* nor *Sign in with e-mail
code*. To switch all of it on:

1. In `/etc/scriniarius/context.xml`, uncomment the block of the entries `smtp_active` to `mail_sender` and set the
   values of your mail provider.
2. Set the password of the mail account as the secret `smtp_pass` in *Administration › System › Secrets*.
3. Give every account an e-mail address, in the form of the person in *Administration › Access control › People*.
   Without one, no code is sent, and the user is not told: the login page does not reveal which accounts exist. Do not
   forget `root`.

Both send a code of six digits, valid for five minutes. With *Forgot password?* the user sets a new password, with
*Sign in with e-mail code* the user is signed in. An account with a second factor has to confirm this as well. Whoever
reads the mailbox of an account without a second factor can therefore take over the account. If a mail cannot be sent, `scriniarius.log` has the reason.

### Logging

The app writes into `/var/log/scriniarius`, its own directory, and nothing to the console, so its lines
are not in Tomcat's journal (`journalctl -u tomcat10`), which it shares with the other applications:

| File | Content | Rotation |
| --- | --- | --- |
| `scriniarius.log` | The log of the app (level `info`), from the first line of its start. | At midnight into `scriniarius-<YYYY-mm-dd>.log.gz`; the newest 14 are kept. |
| `scheduler.log` | The engine's scheduler and its tasks. | At 1 MB into `scheduler.<n>.log`; five are kept. |
| `memory.log` | The memory observer. | At 1 MB into `memory.<n>.log`; five are kept. |

If a file manager cannot sign in to the file access, `scriniarius.log` names the reason and the login name
it sent. If there is no such line, the login name and the token have not reached the app.

log4j rolls the files itself (no logrotate: log4j keeps the file open, `copytruncate` would lose
lines). The directory is the engine's log directory, the alias `%LOG_PATH%`, set to
`/var/log/scriniarius` by `tl_log_dir` of `context.xml` (the engine's default would be
`/var/lib/scriniarius/logs`): the log viewer of the administration lists and downloads the same files. Two
files of the deploy aspect `scriniarius/deploy/debian` write there: `WEB-INF/conf/logging/default.xml`,
which TopLogic loads at startup in place of the engine's file of that name (console and
`top-logic.*.log`), and `WEB-INF/classes/log4j2.xml` for the first moments before it, with the
directory written literally, as log4j reads it before the aliases exist. `bin/build-deb.sh` checks
that `context.xml`, both files and the systemd drop-in name the same directory. An upgrade appends to the
same file; `apt purge` deletes the directory. Tomcat's own messages about the app (deployment,
undeployment) stay in Tomcat's log (`/var/log/tomcat10`, the journal).

### Database and secrets

The war of the package uses the engine's H2 connection pool (`db-h2.xml`): the database file is
`h2_name` of `context.xml`. **It has no password**: H2 encrypts nothing with it, so a password beside the
database protects nothing, but whoever loses it is locked out. What protects the data are the rights of the
directory: only `tomcat` and `root` can read it. The log has a warning at each start that `h2_passwd` is not
set; it has no meaning.

**A database created by a version up to 1.7 has a password**, which the package generated into
`/var/lib/scriniarius/secrets/h2_passwd`. It keeps it and opens only with that file, so a copy of the database
needs a copy of the file. *Wrong user name or password* in the log means that the file is missing or does not
fit, or that the user is another one (`h2_user` of `context.xml`; the package uses `toplogic`, a development
checkout `user`).

To remove the password, as `root`:

```bash
cp /var/lib/tomcat10/webapps/scriniarius/WEB-INF/lib/h2.jar /root/h2.jar
rm /etc/tomcat10/Catalina/localhost/scriniarius.xml   # only the link
while [ -e /var/lib/tomcat10/webapps/scriniarius ]; do sleep 1; done
cd /var/lib/scriniarius
cp -a h2.mv.db /root/h2.mv.db.with-password
java -cp /root/h2.jar org.h2.tools.Shell -url "jdbc:h2:/var/lib/scriniarius/h2;IFEXISTS=TRUE" \
  -user toplogic -password "$(cat secrets/h2_passwd)" -sql "ALTER USER toplogic SET PASSWORD ''" \
  && mv secrets/h2_passwd /root/h2_passwd
chown tomcat:tomcat h2.*
dpkg-reconfigure scriniarius
```

Keep `/root/h2_passwd` as long as you keep backups made before: going back to one needs the file in `secrets`
again. The copy of the database can be deleted once Scriniarius runs.

### Data on another partition

The files of the documents, the search index and the backups are in `/var/lib/scriniarius/var` and may be on another
partition. The database stays in `/var/lib/scriniarius`.

**A partition mounted at `/var/lib/scriniarius/var`** needs no setting. Mount it while Tomcat is stopped, and let the
directory belong to `tomcat`.

**A symbolic link** needs write access for Tomcat, since the package grants it for `/var/lib/scriniarius` only.
Without it, Scriniarius does not start, and the log says, though the partition itself can be written:

```
Cannot open the search index in /var/lib/scriniarius/var/tl-search: /data/scriniarius/tl-search/...: Read-only file system
```

Grant it for the target of the link in a drop-in of your own, which an upgrade of the package keeps. As `root`, here
with the target `/data/scriniarius`:

```bash
mkdir -p /etc/systemd/system/tomcat10.service.d
printf '[Service]\nReadWritePaths=/data/scriniarius\n' > /etc/systemd/system/tomcat10.service.d/scriniarius-data.conf
systemctl daemon-reload
systemctl restart tomcat10
```

This restarts the other applications of the same Tomcat, too. If the target is missing when Tomcat starts, for example
because the partition is not mounted, Tomcat does not start at all.

To move the data there, stop Tomcat first, and grant the access as above instead of starting it:

```bash
systemctl stop tomcat10
install -d -o tomcat -g tomcat -m 0750 /data/scriniarius
cp -a /var/lib/scriniarius/var/. /data/scriniarius/
mv /var/lib/scriniarius/var /var/lib/scriniarius/var.old   # delete it once Scriniarius runs
ln -s /data/scriniarius /var/lib/scriniarius/var
```

If the message stays, the partition may be mounted read-only (`findmnt -T /data/scriniarius -o TARGET,OPTIONS`), for
example after an error of the file system. *Permission denied* instead means that `tomcat` may not write there.

## Reverse proxy

TLS and a public host name belong to a reverse proxy in front of Tomcat on the same host:
`/usr/share/doc/scriniarius` has an example for nginx (`nginx-scriniarius.conf`) and one for Apache
(`apache-scriniarius.conf`), with the `X-Forwarded-*` headers and no buffering for the event stream
of the UI. The context `/etc/scriniarius/context.xml` has Tomcat's
`RemoteIpValve`, which takes the client's address, scheme and host from the `X-Forwarded-For`,
`X-Forwarded-Proto` and `X-Forwarded-Host` headers of a proxy connecting from the loopback interface
only; from any other address the headers are ignored. A proxy on another host needs its address in
the valve's `internalProxies`. Set `tl_host` there to the public address.
The proxy has to send `X-Forwarded-Proto: https`, which Apache does not do by itself: without it, the
application takes the connection for an unencrypted one, and its cookies lack the attribute `Secure`. The
browser's developer tools show it at the cookies `JSESSIONID` and `remembered-device`.
Without TLS, for example on a server in the home network, nothing has to be set: the application works over
HTTP, and its cookies are sent without `Secure`.
External agents send files to one-time addresses below `/scriniarius/mcp-upload/`, built from that
address; the examples do not log them, because the address contains its secret (valid for 15 minutes
and one file). nginx limits the size of an upload: its example allows 512 MB for scans, uploads and
files sent to `/scriniarius/dav`. Apache does not limit what it passes on, `LimitRequestBody` has no effect
there. Tomcat listens on all interfaces at port 8080 unless its `server.xml`
says otherwise; that is Tomcat's configuration, not the package's.

### Passkeys

Signing in with a passkey needs HTTPS and `tl_host`, set to the address the users open in the browser, for
example `https://scriniarius.example.org`. It works at this address only. A passkey is bound to the host name:
if the host name in `tl_host` changes, all existing passkeys become unusable, and the users create new ones
after signing in with their password.

Where passkeys cannot work, the button "Sign in with passkey" on the login page is disabled, and its tooltip
tells the reason: the page is not opened over HTTPS, or it is opened at another address than `tl_host`.
Without `tl_host`, the tooltip says that passkeys are not set up for this installation, and the log has an
`ERROR` of `PasskeyService` at every start. Signing in with the password works in any case.

## Office files

Files of Word, Excel and PowerPoint, of OpenDocument and text files are turned into PDF files by LibreOffice. The package
recommends `libreoffice-writer-nogui`, `libreoffice-calc-nogui` and `libreoffice-impress-nogui`, which `apt` installs
with it unless told otherwise. On a Debian 13 with Tomcat and Java, these are a download of about 205 MB and 780 MB on the
disk, or 115 MB and 395 MB with `--no-install-recommends`. Without them, such files are stored when they are added and wait, with a
message in the inbox that says so; everything else works, also electronic invoices in XML (XRechnung), whose PDF files the application makes itself. After installing them later, nothing has to be restarted, and the waiting files are converted.

- One file is converted at a time, before it is read, by a process of the user `tomcat` that ends with the conversion. It
  works in a directory of its own in the temporary directory of Tomcat, which is deleted afterwards.
- A file may take three minutes and its PDF file may have 200 MB. After that the document has failed, with the
  reason. The settings are the properties of `OfficeConfig`.
- If LibreOffice fails with every file, the documents wait. The inbox shows the reason, and it is tried again from time to time.
- The files come from others. LibreOffice gets a cleaned copy without macros, embedded files and links to other
  files or to the network, none of the environment of Tomcat, and limits for time, memory and the size of files.
- A document looks like the original only if its fonts are there. For those of Word, `fonts-crosextra-carlito`
  (Calibri) and `fonts-crosextra-caladea` (Cambria) have letters of the same width.

## Text recognition

A scan is found by its text once the language model has read it. While that does not answer or is not set up, or if the
reading of a document has failed, Tesseract recognizes the text on the server, for the search only. The package recommends
`tesseract-ocr`, `tesseract-ocr-script-latn` (all languages written in Latin letters) and `tesseract-ocr-osd` (which way up a page
is). Without them, scans are found after the reading; everything else works, also finding PDF files with text.
After installing them later, nothing has to be restarted: the next attempt is at most a minute away while scans wait.

For another script or language, install its data and name it in `/etc/scriniarius/context.xml`, for Greek beside Latin:

```bash
sudo apt install tesseract-ocr-script-grek
```

```xml
<Environment name="tl/tl_scriniarius_text_recognition_languages" value="Latin+Greek" type="java.lang.String" override="false"/>
```

- The names are those of the files in `/usr/share/tesseract-ocr/5/tessdata` without `.traineddata`, e.g. `Latin`, `Greek`, `Cyrillic`
  for scripts and `deu`, `fra` for single languages; `tesseract --list-langs` lists them. Every further one takes more time.
- If the data of one is missing, no text is recognized: the log has a warning, and the page of the service
  *Text of the files* in *Administration › System › Services* names it. The scans wait and are caught up once it is there.
- One page is recognized at a time, by a process of the user `tomcat` with a single thread, which takes about two to four seconds
  a page. It gets a picture made by the application, a directory of its own that is deleted afterwards, none of the environment of
  Tomcat, and limits for time and memory. A page that takes longer than a minute is left out, as is what
  is beyond 500 pages or half an hour of a file.
- After an upgrade from a version without this, the documents that are there are caught up in the background.

## Scanning

Scanning calls the program `scanimage` of SANE. The package recommends `sane-utils` and
`sane-airscan` (network scanners that speak eSCL or WSD), which `apt` installs with it unless told
otherwise; everything but scanning works without them. The program runs as the user `tomcat`:
`sudo -u tomcat scanimage -L` lists the scanners it sees. A USB scanner needs that user in the group
`scanner` (`sudo adduser tomcat scanner`), effective at Tomcat's next start.

*Scanners - New scanner* searches with the same program, on the server and not on the computer of the
browser. A network scanner is found by its announcements (mDNS), which must reach the server: they do
not cross into another subnet by themselves, and a firewall on the server may hold them back (UDP port
5353). For a scanner that is not found, *Enter address* takes its IP address or host name. The server
then asks there for eSCL, on the ports 443 (HTTPS), 80 and 8080 (HTTP).

### Scanners that store into a network folder

A scanner with buttons of its own can often store a scan in a network folder (SMB). Scriniarius takes
files from a directory, the inbox folder; Samba, or anything else that writes files, puts them there.
It is off until the directory is set:

1. Create the directory, owned by `tomcat`:
   `sudo install -d -o tomcat -g tomcat -m 0750 /var/lib/scriniarius/inbox`
2. In `/etc/scriniarius/context.xml`, uncomment the entry `tl_inbox_dir`. (A `context.xml` kept from
   an older version has no such entry: copy it from
   `/etc/scriniarius/context.xml.dpkg-dist`.)

Scriniarius does not create the directory itself, so that a mounted one that is missing is noticed: the
log says so once, and files are taken as soon as it is there. A directory outside
`/var/lib/scriniarius` needs write access for Tomcat: `sudo systemctl edit tomcat10` with
`ReadWritePaths=<directory>` in the section `[Service]`, effective at Tomcat's next start.

In the directory, Scriniarius creates a folder for each area, named like the area. What is put into
`/var/lib/scriniarius/inbox/Archiv` goes to the inbox of the area "Archiv", and is read and filed. Nobody is named as
the one who added the document. An area that is renamed gets a new folder: the share of the scanner has to be changed
as well.

- The directory is checked every 5 seconds. A file is taken when it has not changed for 30 seconds,
  and deleted once it is stored. The deletion does not wait for the filing.
- A file larger than 100 MB is moved to the folder `rejected` in the folder of the area. The log has
  the reason. A file of any type is taken; one the application cannot read is only stored. The
  extension of the name has to fit to the content, so the scanner has to store a PDF file as `.pdf`.
- After any other failure the file stays and is tried again. The log has the failure once.
- Subfolders, symbolic links, empty and hidden files and files ending in `.part`, `.tmp` or `.crdownload` are
  left alone.
- A folder that is not named like an area is left alone with all files in it, e.g. after its area was renamed or
  deleted. The log names it once. This is also what becomes of the folders of the users that a version
  before the areas has made: move the files in them to the folder of an area, and change the shares. Before
  creating an area named like a login name, empty the old folder of that user: its files would go to that area.

A Samba share for each area, in `/etc/samba/smb.conf`:

```ini
[scan-family]
   path = /var/lib/scriniarius/inbox/Family
   valid users = smb-scan
   read only = no
   force user = tomcat
   create mask = 0640
```

`force user = tomcat` lets the scanner write into the folder and Scriniarius delete the files. The
scanner signs in with an account of its own that can do nothing else:

```bash
sudo adduser --system --no-create-home smb-scan
sudo smbpasswd -a smb-scan
sudo systemctl reload smbd
```

A scanner with several buttons gets a share for each area: the first button stores into `scan-family`,
the second into `scan-company`, and each scan arrives in the inbox of the area whose button was pressed.
Whoever can write to a share adds documents to that area, with or without being a member.

### Scanners that store over SFTP

A scanner that stores its scans on an SFTP server needs no network folder: Scriniarius takes them itself, at
a port of its own. It is off until the port is set: in `/etc/scriniarius/context.xml`, uncomment the entry
`tl_sftp_port`, with the value 2222 or another free port. (A `context.xml` kept from an older version has no
such entry: copy it from `/etc/scriniarius/context.xml.dpkg-dist`.) If the port cannot be opened, the
log says so, and Scriniarius runs without it.

**The reverse proxy does not cover this port.** Tomcat's process opens it on all interfaces. Let the
firewall admit it from the local network only.

With the port open, the administration has the page *Access control › Scan accesses*. An access belongs to a
scanner, not to a user; an administrator sets it up there:

1. *New access* asks for a name, which is the login name of the scanner (letters from A to Z, digits, `.`,
   `_` and `-`), for the area its scans go to, and how it signs in. The area can be changed later, which
   applies to new scans only; the name cannot.
   - **Password**: Scriniarius makes one, 24 letters and digits. It is shown once.
   - **Public key**: the scanner has the private key, you paste the public one, in the format of OpenSSH
     or of RFC 4716. RSA with 2048 to 7680 bits, ECDSA and Ed25519 are accepted.
2. The access shows what the scanner needs, now and later: host, port, login name, and the public keys of
   the server (RSA, ECDSA, Ed25519) to download, for a scanner that checks the server. The files are named
   after the server, such as `scriniarius-archive.example.org-rsa.pub`.
3. Delete the access when the scanner is given away. It can then store nothing more, not even over a
   connection that is still open. An access is also deleted together with its area.

In former versions an access belonged to a user. The upgrade deletes these accesses: create them anew and enter
the new login name, and the new password if it signs in with one, at the scanner.

Neither the password of the account nor an access token signs in here, and the password of an access is
good for nothing else. What the scanner stores arrives in the inbox of the area of the access, and
is read and filed there:

- Whoever may access the area sees the scan, and nobody else. Nobody is named as the one who added it.
- The folder does not matter: every folder exists, and all of them lead to the inbox. A listing shows
  only what was sent in the same connection. Nothing can be read, changed or deleted.
- A file becomes a document when the scanner closes it, before the scanner is told that it is
  stored. If the connection breaks before that, nothing is stored.
- The scanner is told of a failure for a file larger than 100 MB, and for every other file that could
  not be stored. The log has the reason.
- A name for the time of the transfer, renamed afterwards, is no problem; an empty file is ignored; a file
  the area already has is not added again.
- After three wrong attempts to sign in, the connection is closed. The log names the login name and
  the address. A program that offers several keys one after the other, as `sftp` does with the keys of an
  agent, uses up the attempts: `sftp -o IdentitiesOnly=yes -i <key> -P 2222 <name of the access>@<host>`.

The keys of the server are made at the first start with a port and kept in `/var/lib/scriniarius/sftp`,
readable by `tomcat` only. A scanner that knows them refuses a server with other keys, so they stay at
an upgrade and are part of the [nightly backup](#backups). A key that cannot be read is not replaced: the log
names the file, and the server goes on with the others.

An example with a scanner that has a profile for each button, such as the Brother ADS-4300N (**not tried
with this scanner**; which algorithms it supports is not known): one button is for the scans of the family, the
other for those of the company. The administrator creates two accesses, `scan-family` with the area "Family" and
`scan-company` with the area "Company", and the scanner gets a profile for each of them.

| | First button | Second button |
| --- | --- | --- |
| Host, port | the server, 2222 | the server, 2222 |
| Login name | `scan-family` | `scan-company` |
| Sign-in | the password of the access `scan-family` | the password of the access `scan-company` |
| Folder | any | any |
| File type | PDF | PDF |

To sign in with a key instead, let the scanner make a key pair, export its public key, and paste it when
creating the access. One key serves both buttons: paste it into both accesses, and the login name decides
into which area the scan goes. If the scanner checks the server, import the
downloaded key of the server in the type it is set to.

### Mailboxes

An administrator sets up mailboxes in *Administration › Access control › Mailboxes*; the help of the page describes it.
Nothing has to be set in `context.xml`. The server has to reach the mail server, usually at port 993.

- **The passwords** are in the database, encrypted with the key `scriniarius_mail_key`. Scriniarius makes this key
  when the first mailbox is saved, as a file in `/var/lib/scriniarius/secrets`. A nightly backup has the
  database and the key, so a restored Scriniarius goes on collecting; whoever has such an archive can open the
  mailboxes. The copy of the database alone, such as the backup of an upgrade, does not disclose them.
- **Without the key** (deleted, or not copied along with the database) the page shows that the stored password cannot be read: enter
  the passwords again. A purge deletes the key.
- A replaced or deleted password stays in the database for up to about an hour, encrypted, until the engine clears it away.
- **The certificate** of the mail server is checked. For a server with a certificate of your own CA, put the
  certificate of the CA into `/usr/local/share/ca-certificates` as a `.crt` file, call
  `sudo update-ca-certificates` and restart Tomcat (**not tried**).

## Moving an archive from a development checkout

The checkout must be on the same version as the package or an older one. As `root`:

1. Stop the application of the checkout. Install the package, then remove the link
   `/etc/tomcat10/Catalina/localhost/scriniarius.xml` and wait until
   `/var/lib/tomcat10/webapps/scriniarius` is gone.
2. Replace `/var/lib/scriniarius/h2.mv.db` by `scriniarius/tmp/h2.mv.db`, and `/var/lib/scriniarius/var` by
   `scriniarius/tmp/app-data/var`.
3. In `/etc/scriniarius/context.xml`, uncomment the entry `h2_user` with the value `user`: a development
   database is created with that user, the package uses `toplogic`.
4. If the developer has a file `~/.top-logic/secrets/h2_passwd`, the database has that password: copy the
   file to `/var/lib/scriniarius/secrets/`. Otherwise there must be no `h2_passwd` in that directory. Copy
   the other secrets the installation needs from the same folder.
5. Copy `scriniarius/local-conf/*.config.xml` and, if present, `variables.properties` to
   `/var/lib/scriniarius/autoconf`.
6. `chown -R tomcat:tomcat /var/lib/scriniarius`, `chmod 600 /var/lib/scriniarius/secrets/*`, then
   `dpkg-reconfigure scriniarius`.

## Upgrading

`sudo apt update && sudo apt upgrade` (or `apt install` of a newer package) stops the app, not
Tomcat, and backs up the database first; the settings and the data stay, and the new version migrates
the database at its start:

1. `preinst` takes the context descriptor `/etc/tomcat10/Catalina/localhost/scriniarius.xml` away
   (only the link). Tomcat undeploys the app, which closes the database; the script waits until no
   process holds `/var/lib/scriniarius/h2.mv.db` open (at most 5 minutes) and until Tomcat has
   removed its unpacked copy of the old war.
2. It copies the database, gzip-compressed, to
   `/var/lib/scriniarius/var/backup/h2-<old version>-<YYYYmmdd-HHMMSS>.mv.db.gz` (owner `tomcat`, mode 0640)
   and keeps the newest five of these. The nightly [backups](#backups) in the same directory have other
   names and do not count.
3. dpkg unpacks the new war; `postinst` creates the link again, and the running Tomcat deploys
   the new version. Former versions kept the backups in `/var/lib/scriniarius/backup`: `postinst` moves
   them to `var/backup` and removes the old directory if it is empty then. A backup that cannot be moved
   (disk full) stays where it is, a message says so, and the next upgrade tries it again.

Documents that were waiting to be read or being read are read after the start; they need not be finished
before the upgrade.

**From a version before 1.6.0, upgrade to 1.6.0 first** and start it once; a newer version does not start on
such a database. A version after 1.7.0 says so in the log and leaves the database as it is. The version
installed is shown by `dpkg -s scriniarius`. The apt repository holds the newest two versions only, the
package of 1.6.0 is an asset of its release:

```bash
curl -fLO https://github.com/haumacher/scriniarius/releases/download/v1.6.0/scriniarius_1.6.0_all.deb
sudo apt install ./scriniarius_1.6.0_all.deb
# wait until the login page appears, about a minute, then:
sudo apt update && sudo apt install scriniarius
```

If a newer version was installed already, install the package of 1.6.0 with `--allow-downgrades` and go
[back to the backup](#going-back-to-a-backup) the upgrade has made (**not tried**).

If the app does not start after an upgrade and the log names a file of `/var/lib/scriniarius/autoconf`,
move that file away and run `dpkg-reconfigure scriniarius`.

If the app does not stop in time, or the backup fails (disk full), the upgrade is aborted with the
reason and the old version is deployed again (`postrm abort-upgrade` restores the descriptor as
well). Stopping Tomcat (`systemctl stop tomcat10`) and repeating the upgrade then backs up the closed
database without waiting. **This backup has the database only**, to go back to the version before. It does
not replace the [backup of the host](#backups).

`dpkg-reconfigure scriniarius` stops the app and makes a backup in the same way; it counts among the
five.

`context.xml` is a conffile: an upgrade whose package changes it and finds it changed by the
administrator asks as dpkg does for every conffile; `apt-get -o Dpkg::Options::=--force-confold`
keeps it without asking.

### From a version without areas

Everything there is goes into the area "Archiv", which is open to all users. **The members of the dossiers are
given up**, since only an area decides on access. If there were any, the log has a warning with the number of
these dossiers, which are open to all users from then on. To keep others out, name the members of the area, or
create an area for these documents and move them there (README, "Areas").

The files in the folders of the users below `tl_inbox_dir` are left where they are (see
[Scanners that store into a network folder](#scanners-that-store-into-a-network-folder)), and ScanMe has to be
connected again: its former connection leads to a folder that no longer exists.

### Going back to a backup

This is for a backup of an upgrade, on the machine it was made on. For a nightly one, see
[Restoring](#restoring).

Take the app away (`sudo rm /etc/tomcat10/Catalina/localhost/scriniarius.xml`, only the link), wait
until it is undeployed (`/var/lib/tomcat10/webapps/scriniarius` is gone), restore the file
(`gunzip -c <backup> > /var/lib/scriniarius/h2.mv.db`, owner `tomcat`), and create the link again with
`sudo dpkg-reconfigure scriniarius`. Documents added after the backup are then unknown to the
database. If the password of the database was [removed](#database-and-secrets) after the backup, put its
file back into `secrets` first. A backup is opened by the version named in its name
(`apt install scriniarius=<version>`, as long as the repository still holds it) or a newer one.

## Backups

**Copy `/var/lib/scriniarius/var` to another machine every night**, with the backup of the host. It has
everything that is needed to restore Scriniarius. Without such a copy, nothing protects you against a
broken disk: the backups Scriniarius makes itself are on the same one.

At 1:30 every night, while it goes on running, Scriniarius writes an archive to
`/var/lib/scriniarius/var/backup/scriniarius-<version>-<YYYYmmdd-HHMMSS>.tar.gz` and keeps the last seven. It
contains what is not in `var`:

- `h2.mv.db`, a consistent copy of the database. **Never copy `/var/lib/scriniarius/h2.mv.db` itself** while
  Scriniarius runs: such a copy may not open.
- `secrets/`, with the password of the database, if it has one, without which it does not open,
  and the key of the passwords of the [mailboxes](#mailboxes),
- `autoconf/`, what was set in the UI,
- `sftp/`, the keys of the SFTP server, if there are any,
- `context.xml`, the settings of `/etc/scriniarius`.

What to observe:

- **Encrypt the backup of the host.** The archives contain the keys of the language models, all passwords and
  the texts of the documents. On the server, only `tomcat` and `root` can read them.
- **Start it after the archive is written**, at 3:00 for example. The files of the documents in `var/blobs` are
  not in the archive. They are never changed, so a copy made later than the archive has all it refers to.
  Documents added after the archive was written are missing after a restore.
- `var/tl-search`, the search index, can be left out: Scriniarius builds it anew. `var/models`, the embedding
  model, can be left out, too, if it can be downloaded again.
- `var` may be a mount or a symbolic link to [another partition](#data-on-another-partition). Then let the backup of the
  host follow it.
- An archive needs room for about twice the size of the database while it is written.
- The night is skipped if Scriniarius does not run at 1:30.
- The scheduler cancels a backup after 20 minutes (`max-tasktime` of the service *Scheduler*). Copying a
  database of 350 MB took half a minute on a desktop computer.

*Administration › System › Scheduler* shows when the task *Backup* ran last, and whether it failed. Its message
names the archive and its size, or the reason of the failure, and `scriniarius.log` has the same. A failed backup
leaves no archive and deletes no older one. The task can also be started there by hand.

### Checking a backup

As `root`, on the copy of the host's backup:

```bash
tar -tzf scriniarius-<version>-<time>.tar.gz   # lists the files; an error means that the archive is damaged
```

That it can be restored is only certain once you have done it: restore it on another machine or in a container
as described below, sign in, and open a few documents. Do this once in a while.

### Restoring

On a new machine or on the same one, as `root`, with the copy of `var` in `/path/to/copy`:

1. Install Scriniarius in the version of the archive's name, or a newer one. Then take the app away
   (`rm /etc/tomcat10/Catalina/localhost/scriniarius.xml`, only the link), and wait until it is undeployed
   (`/var/lib/tomcat10/webapps/scriniarius` is gone).
2. Remove the new, empty database and put the copy of `var` and the content of the newest archive in place:

   ```bash
   cd /var/lib/scriniarius
   rm -rf h2.mv.db var/tl-search secrets/h2_passwd
   cp -a /path/to/copy/. var/
   archive=$(ls -t var/backup/scriniarius-*.tar.gz | head -n 1)   # the newest, or another one
   tar -xzf "$archive" --exclude=context.xml
   tar -xzOf "$archive" context.xml > /etc/scriniarius/context.xml
   chown -R tomcat:tomcat /var/lib/scriniarius/. var/.
   ```

3. Look through `/etc/scriniarius/context.xml` if the machine has another name or address (`tl_host`, the reverse
   proxy), then start the app with `dpkg-reconfigure scriniarius`.

The accounts, their passwords, the language model and all settings are those of the time of the archive. What
was being read then is read again. The run that made the archive was not finished in it: the scheduler shows it
as failed or not at all.

### Files the engine deletes

The engine deletes files in `var/blobs` that no revision of the database refers to, every night at 2:30. The file of
a document that was replaced or deleted is one of them as soon as the [history](#history) of that time is
discarded. The package has set the time a file is left alone after it was written to 30 days (`grace-period` of the task
`BlobGarbageCollectionTask`), longer than the nightly backups are kept. If you keep more of them, raise it as well.

## History

Every change leaves the former state in the database: the file that was replaced, the document that was deleted. The task
*History* of the scheduler discards what is older than 90 days, every Sunday at 3:00. Former content is
therefore gone after 97 days at the latest, and its file in `var/blobs` one night later. What is there now stays, and so do all
changes of the last 90 days. A deleted document leaves the list "Deleted documents" when it can no longer be restored.

**The first run after the upgrade discards everything older than 90 days**, however many years that is.

One thing is not discarded: the engine records every request to the language model with its instructions, its thinking and its answer,
and so the text of the document it has read, and keeps this in *Administration › AI › Activity* for good.
[In an urgent case](#in-an-urgent-case) tells how to delete it. The file of the document is recorded with its name only.

The tokens and the cost each account has used are kept for 365 days, with the name of the account, but nothing of what was asked or
answered. The variable `tl_ai_usage_retention_days` sets another number of days, 0 keeps them for good.

- *Administration › System › Services*, service *Task scheduler*, task *History*, has the period (`retention-period`) and the
  schedule. The task is switched off with *Deactivate* in *Administration › System › Scheduler*, which also shows
  its runs and starts it by hand.
- **Keep the history longer than the backups, or a restored backup may lack files.** 90 days are far more than the seven
  nights the package keeps.
- While the task runs, Scriniarius is in the maintenance window. Everybody is signed out. The file access, SFTP, the mailboxes and
  the inbox folder take nothing: a file manager or a scanner gets an error and can send the file again, mails and files in
  the folder stay where they are. Afterwards Scriniarius restarts its services by itself, and a document that was being read is
  read again.
- If Scriniarius does not run on Sunday at 3:00, that week is skipped, and the next run discards the more. On a machine that is
  off at that time, choose another one.
- A run takes seconds: 8 in all, 2 of them for discarding, with a database of 1.2 GB with 6300 documents, five former files
  of most of them, on a desktop computer. Announcing it to those who are signed in takes 20 seconds more.
- The scheduler asks the task to stop after 20 minutes. That is harmless: the task runs to its end, and the services are
  restarted.
- **`h2.mv.db` does not get smaller by itself.** What was discarded leaves room in it that is used again. To make the file smaller, take
  a compact copy, as each archive of the [backup](#backups) has one: start the task *Backup* by hand, take the app
  away, and put the `h2.mv.db` of this archive in place as in [Going back to a backup](#going-back-to-a-backup). What
  has changed after the archive was written is lost, so enter the maintenance window before. In the case above, 1.2 GB became
  0.2 GB. The files in `var/blobs` free their space as soon as they are deleted.
- The nightly backup must be finished by 3:00: the restart ends one that still runs, and that night has none.

### In an urgent case

A password was leaked, or somebody's documents have to be erased at once. The present files and documents have to be replaced
or deleted first. Then, as an administrator:

1. Delete what the language model has read. The engine records each request and its answer, with the text of the document, and shows
   them in *Administration › AI › Activity*. They are not part of the documents, and nothing deletes them by itself. In
   *Administration › Development › Script console*, enter this and press *Apply*:

   ```
   all(`tl.ai.execution:AgentSession`)
     .filter(s -> $s.get(`tl.ai.execution:AgentSession#title`).stringStartsWith("ai.chat"))
     .foreach(s -> aiSessionDelete($s))
   ```

   Conversations with Albert are not among them. Whoever had one about the document deletes it in the list of conversations.
2. Enter the maintenance window in *Administration › System › Maintenance mode*.
3. Choose *Compact history* in *Administration › System › Database*, enter the present time or a later one, and press *Compact*.
   **Nothing that was deleted or replaced before can be restored any more, in any area.** Closing the report restarts
   the services and signs everybody out, you too. Sign in again.
4. The titles of the deleted documents are now off the list, but still in the history. Repeat step 3 to discard them, too.
   Then leave the maintenance window.
5. Files written in the last 30 days are still in `var/blobs`. To delete them, set `grace-period` of the task
   `BlobGarbageCollectionTask` to `1h` (service *Task scheduler*), start the task by hand in *Administration › System ›
   Scheduler*, at the earliest an hour after the file was written, and set the period back to `30d`.
6. The archives in `var/backup` and the copies the host has made still have the former content. Delete them. Those you keep
   may no longer be restored completely, so start the task *Backup* by hand afterwards.
7. Remains of deleted content may still be in unused parts of `h2.mv.db` and in the search index until they are written over.
   To remove them, too, put the `h2.mv.db` of the new archive in place as described [above](#history), and delete
   `var/tl-search` while the app is away. Scriniarius builds the index anew.

## Removing

- `sudo apt remove scriniarius` undeploys the app: `prerm` takes the descriptor away and waits (at most
  5 minutes) until the app has closed the database and Tomcat has removed its unpacked copy, before
  the war is deleted. The settings, the passwords, the data and the logs stay; installing the package
  again continues with them.
- `sudo apt purge scriniarius` also deletes the settings (`/etc/scriniarius`), the logs
  (`/var/log/scriniarius`) and all secrets but the password of the database, if it has one.
- **The data in `/var/lib/scriniarius` are never deleted by the package**: the database with its password
  (`secrets/h2_passwd`), if it has one, the backups, the documents and the settings of the UI (`autoconf`).
  The nightly backups in `var/backup` contain all secrets, also those a purge deletes. A later
  installation uses the database again; the accounts keep their passwords. Delete the directory by hand
  to remove the data.

## Building locally

In the repository root (Maven 3.8.9 or newer, Java 21, `dpkg-deb`, `python3`, `unzip`):

```bash
mvn install -Pdebian -DskipTests=false   # the tested app; scriniarius/target/scriniarius-<version>-app.war
bin/build-deb.sh                         # target/scriniarius_<version>_all.deb
```

The profile `debian` of `scriniarius/pom.xml` builds a war of its own: the deploy aspect
`scriniarius/deploy/debian` selects the H2 connection pool (`db-h2.xml`) instead of the container's JNDI
data source that the engine adds to every war (`tl.app.metaConfAddons.db`), adds the nightly backup
(`scriniarius.backup.config.xml`), leaves out the development
settings of `deploy/local` (the database in `./tmp`, the developer's secrets folder, the debug
switches, the dump of missing resources), brings the logging described above, and puts the H2 driver
into `WEB-INF/lib`.

`bin/build-deb.sh` refuses a war that is not the one of the profile (no H2 driver, another
`metaConf.txt`, no nightly backup, another log directory), a `context.xml` that is not well-formed, lacks a path or a
variable of the app's configuration or holds a secret, and a war containing private data (`tmp/`,
`local-conf/`, `local.conf.xml`, an H2 database file, a PDF outside the engine's own folders). The
package contains the war, the systemd drop-in, the settings and the files of
`/usr/share/doc/scriniarius`, nothing else: check with `dpkg-deb --contents`.

Without a tag on `HEAD` the package version names the commit with its time in UTC:
`1.0.0~git20261207184959.49aef02` for the app version `1.0.0-SNAPSHOT`, older than the later release
`1.0.0`, and two snapshots ordered by their time. With a tag `vX.Y.Z` on `HEAD` the version is
`X.Y.Z`, and the script refuses to build when `pom.xml` has another version.

`bin/apt-repo.sh <site dir> <release dir>` builds the repository from the packages of a directory,
signed with the only secret key of the GnuPG keyring (or `$APT_SIGNING_KEY_ID`), its passphrase in
`$APT_SIGNING_PASSPHRASE`; it needs `apt-ftparchive` (`apt-utils`) and `gpg`.

## Releasing

A release is a tag `vX.Y.Z` on the commit of `main` whose POMs have the version `X.Y.Z`. The version is
in the root `pom.xml` (`<artifactId>scriniarius-build</artifactId>`, the line after it) and in the
`<parent>` of the modules:

```bash
# 1. The release commit
mvn -q versions:set -DnewVersion=X.Y.Z -DgenerateBackupPoms=false
git commit -am "Release X.Y.Z." && git tag vX.Y.Z
# 2. The next development version
mvn -q versions:set -DnewVersion=X.(Y+1).0-SNAPSHOT -DgenerateBackupPoms=false
git commit -am "Version X.(Y+1).0-SNAPSHOT after the release X.Y.Z."
git push origin main vX.Y.Z
```

The tag starts the workflow `.github/workflows/debian-package.yml`:

1. Job `deb`: checks that the tag names the version of `pom.xml`, builds and tests the app
   (`mvn -B -Pdebian -DskipTests=false install`), builds the package (`bin/build-deb.sh`, version
   `X.Y.Z`), uploads it as the artifact `scriniarius-deb` of the run and publishes the GitHub release
   `vX.Y.Z` with the package as its asset and generated notes.
2. Job `apt`: imports the signing key of the repository secrets `APT_SIGNING_KEY` (the secret key,
   armored or base64) and `APT_SIGNING_PASSPHRASE`, downloads the packages of the newest two GitHub
   releases (the source of truth; the release the run has just made is among them) and builds the
   whole site with `bin/apt-repo.sh`: it writes the indexes with `apt-ftparchive` (`binary-all` and,
   identical, `binary-amd64` and `binary-arm64`), signs `Release` (`InRelease`, `Release.gpg`),
   publishes the public key beside it (`scriniarius-archive-keyring.gpg`, `.asc`) with an `index.html`
   naming its fingerprint, verifies the signatures, and deploys the site with `actions/deploy-pages`.

A push to `main` builds the package as an artifact of the run
(`gh run download <run> -n scriniarius-deb`), kept for 30 days, and publishes nothing. The workflow also
starts by hand (`workflow_dispatch`): on a branch it does the same as a push to `main`, on a tag the
same as the push of the tag.

What the repository must provide:

- **Pages source "GitHub Actions"** (Settings › Pages › Build and deployment). The site is never a
  branch: a package (about 220 MB) is above the 100 MB of a file in git.
- **The environment `github-pages` must admit the tags `v*`** (Settings › Environments ›
  `github-pages` › Deployment branches and tags: add a rule of the kind "tag" with the pattern
  `v*`). GitHub creates the environment admitting only the default branch; without the rule the job
  `apt` of a tag is rejected before it starts, after the release was already made (add the rule and
  re-run the job).
- The secrets `APT_SIGNING_KEY` and `APT_SIGNING_PASSPHRASE`.

Pages replaces the whole site with every deployment, which is why only a release updates the
repository and why it holds the newest two packages (a Pages site holds at most 1 GB). Runs deploy
one after the other (concurrency group `apt-repository`). Pages takes only the first deployment of a
commit: a second one reports success and changes nothing. A release whose job `apt` failed is
published by re-running that job, or the workflow by hand on the tag, after the cause is fixed (an
existing release keeps its package: a published version never changes its content); a release whose
build was wrong gets a new version, not a moved tag.

## Verified

On 2026-12-25 with packages of the version 1.0.0-SNAPSHOT, in containers with systemd, a running
`tomcat10` and a second application in it (Debian 13 with systemd 257, Ubuntu 24.04 with systemd 255).
Tomcat kept its process throughout, except where a restart is named.

- **Installation** into the running Tomcat (`systemctl bind`) on both systems: login as `root` with the
  password from the log, the log in `/var/log/scriniarius` and no line of the app in Tomcat's journal, no
  setting in the environment of Tomcat. Where the bind is refused, the app is not deployed, and runs
  after the restart and `dpkg-reconfigure` of the message.
- **Settings**: saving `context.xml` deploys the app again. A provider, a variable and a secret set in
  the UI and two uploaded documents (one in the database, one in `var/blobs`).
- **Upgrade**: provider, variable, secret and the document uploaded before it are still there, a backup
  exists; a changed `context.xml` stays, also when the package changes it too (`--force-confold`); with
  a full disk the upgrade is aborted and the old version runs again. Going back to a backup.
- **Removal, purge** and an installation on the kept data.
- **Moving an archive** from a development checkout, with and without a database password.
- **Repository**: built with a test key, signatures checked, read by `apt` with `signed-by`.
- **nginx** with the shipped example: login page over HTTPS.

On 2026-12-27 with a package of the version 1.7.0-SNAPSHOT, in containers with Debian 13, invented documents and a
stand-in for the language model:

- **Upgrade from 1.6.0** with `var` as a symbolic link to another file system and five backups in the old
  directory: they are moved, the newest five stay, the old directory is gone. With a dangling link and with a
  full disk the upgrade is aborted and the old version runs again. A backup too large to be moved stays, with a
  message, and is moved by a later `dpkg-reconfigure`.
- **Nightly backup**, started on the page *Scheduler* while documents were being read. The page shows a successful
  and a failed run with their messages.
- **Restoring** from a copy of `var` alone in a container with another host name, with the commands above, with and
  without `var/tl-search`: login as `root`, all 48 documents identical to the originals, the language model
  still set, the waiting documents are read, the search index is built anew, the backup runs there.

On 2026-12-27 with a package of the version 1.7.0-SNAPSHOT, in a container with Debian 13, systemd and LibreOffice 26.8:

- **Office files**: installed with the recommended packages. A Word file put into the inbox folder was converted by the
  Tomcat of the package under its restrictions (`ProtectSystem=strict`, `NoNewPrivileges`, `PrivateTmp`), with nothing left in the
  temporary directory.

On 2026-12-27, in a container with Debian 13:

- **Apache** 2.4.72 of Debian 13 with the shipped example, in front of a stand-in for Tomcat: scheme, host and
  client in the `X-Forwarded-*` headers, also when a client sends its own; encoded names, the event stream as it
  is written, an upload of 300 MB, and no address below `/scriniarius/mcp-upload/` in the logs.

On 2026-12-27 with a package of the version 1.7.0-SNAPSHOT, in a container with Debian 13, systemd and Tesseract 5.5.0:

- **Text recognition**: installed with the recommended packages of Tesseract, without a language model. Pictures of invented
  German and French letters, one upside down and two askew, were recognized by the Tomcat of the package under its restrictions
  and found by the search, with nothing left in the temporary directory.

On 2026-12-30 with a package of the version 1.8.0-SNAPSHOT, in containers with Debian 13, without systemd and with an empty archive:

- **Installation** without a password of the database, a purge, and an installation on the kept data.
- **Upgrade from 1.7.0**: the database keeps its password. Then the password was removed with the commands above.

On 2026-12-30 with the package of 1.8.0, in containers with Debian 13 and systemd:

- **Data on another partition**: `var` moved behind a symbolic link with the commands above. Without the grant, the
  message named there; with it, Scriniarius runs, and `dpkg-reconfigure` puts its backup there. With the target missing,
  Tomcat does not start. A directory mounted at `var` works without a setting.

Not verified: a backup started by the clock at 1:30, the backup and the restore of a large archive, scanning with a real scanner under Tomcat's systemd restrictions, the inbox folder
with the package, the Samba share and a scanner that stores into it, the SFTP port with the package and
a scanner that stores over it (the SFTP server itself was tried with the client `sftp` of OpenSSH, with
key and password), and the workflow on GitHub with the real signing key.
