# Scan inbox protocol, version 1

How a scan client (the app ScanMe) hands scanned pages to a TopLogic application that contains the
module `scriniarius-scan-inbox`, and how the application asks a client to scan.

All paths are relative to the *endpoint*: the URL of the application followed by `/scan`, e.g.
`https://host/app/scan`. Messages are JSON in UTF-8, pages are sent as they are.

## Roles

- The **application** stores documents. It serves the endpoint.
- A **device** is one installation of the client: a phone, a computer beside a scanner. It makes up
  an identifier of its own once (a UUID) and keeps it. A device belongs to the account it connected
  with.
- A device reaches **scanners**: network scanners, a camera. It tells the application which ones.

## Finding out what the endpoint is

    GET /scan

needs no credential and answers

    {
      "protocol": "scan-inbox",
      "version": 1,
      "application": "Scriniarius",
      "resource": "https://host/app/scan",
      "resourceMetadata": "https://host/app/.well-known/oauth-protected-resource/scan"
    }

`resource` is the endpoint as the application sees it, and the resource the OAuth tokens are issued
for; it equals the `resource` of the protected resource metadata. `resourceMetadata` is absent if
the application does not let clients sign in through OAuth; such an application accepts access
tokens only. A client refuses an answer whose `protocol` is not
`scan-inbox`, and one whose `version` is higher than it knows.

## Credentials

Every other request carries `Authorization: Bearer <token>`. The token is one of:

- an **OAuth access token** of the application (`tloat_...`) for the resource `resource`. The client
  gets it by the authorization code flow with PKCE as the OAuth server of the application
  (`tl-oauth-server`) describes it: protected resource metadata at `resourceMetadata`, from there the
  authorization server metadata, dynamic client registration or a client ID metadata document, the
  browser at the authorization endpoint, the token endpoint with `resource=<resource>`. The scope is
  `scan-inbox:submit`.
- a **personal access token** (`tlpat_...`) with the permission `scan-inbox:submit`, which the person
  creates in the application and gives to the client by hand.

A request without a usable token is answered with `401` and a `WWW-Authenticate: Bearer` challenge; a
token without the scope `scan-inbox:submit` with `403` and the error `insufficient_scope`. That holds
for every request, the waiting request for jobs included: a client with an OAuth token refreshes it
and repeats the request once.

### Connect link

The application shows a link, also as QR code, that connects a client without typing:

    scanme://connect?url=<endpoint>&token=<personal access token>

Both values are percent-encoded. `url` is the endpoint, `/scan` included. `token` may be missing; the
client then signs in through OAuth. A client asks the person before it connects, naming the
application that answers at `url`, so that a foreign link does not redirect scans unnoticed.

## Errors

A request the endpoint refuses is answered with a status of the 4xx or 5xx range and

    {"error": "<code>", "message": "<text for a person>"}

| Status | `error` | When |
|---|---|---|
| `400` | `invalid_request` | A message that cannot be read, a missing or wrong value. |
| `401` | `invalid_token` | No token, or one that is not accepted. |
| `403` | `insufficient_scope` | The token lacks the scope `scan-inbox:submit`. |
| `404` | `unknown_device` | The account has no device of this identifier (any more). The client registers the device and repeats the request. |
| `404` | `not_found` | No such submission, job or target, or one of another account. |
| `409` | `conflict` | The submission is not open any more, a page is missing, the job is taken. |
| `413` | `too_large` | A page larger than `limits.maxPageBytes`, more pages than `limits.maxPages`. |
| `415` | `unsupported_type` | A page of a content type not in `limits.contentTypes`. |
| `500` | `failed` | The application could not store the scan. `message` says why. |

## Devices

### Registering

    PUT /scan/devices/{deviceId}

    {
      "name": "Pixel 9",
      "platform": "android",
      "appVersion": "1.0.0",
      "scanners": [
        {"id": "escl:192.168.1.50", "name": "Brother MFC", "kind": "eSCL", "feeder": true, "duplex": true},
        {"id": "camera", "name": "Camera", "kind": "Camera", "feeder": false, "duplex": false}
      ]
    }

The client sends this after connecting, at every start and whenever the list of its scanners
changed. It creates the device or updates it. `name` is mandatory, everything else optional;
`scanners` lists the scanners the device reaches now, and a missing `scanners` leaves the known ones
alone. A scanner known so far that is not listed is kept as not available, because the application
may refer to it and a network scanner is not found every time. `kind` is a word for the person, not
a value the application acts on. The `id`
of a scanner is chosen by the device and stays the same for the same scanner. `deviceId` consists of
1 to 64 letters, digits, `-`, `_` and `.`.

The answer `200` tells the client what it needs to know:

    {
      "device": {"id": "0b6c...", "name": "Pixel 9"},
      "user": {"name": "bhu", "label": "Bernhard Haumacher"},
      "application": "Scriniarius",
      "targets": [{"id": "scriniarius:Dossier:1234", "label": "Home / Electricity"}],
      "limits": {"maxPageBytes": 33554432, "maxPages": 500, "contentTypes": ["image/jpeg", "image/png", "application/pdf"]}
    }

`targets` are the places of the application a scan can be put, in the order to show them; the list
may be empty. Two accounts may use the same device ID; each has a device of its own then.

### The targets again

    GET /scan/targets

answers `{"targets": [...]}` as above.

### Signing off

    DELETE /scan/devices/{deviceId}

removes the device: `204`. The credential stays valid; the person revokes it in the application.

## Handing in a scan

A scan is handed in as a *submission*: opened, filled page by page, completed. The application stores
nothing before the completion.

### Opening

    POST /scan/submissions

    {"device": "0b6c...", "target": "scriniarius:Dossier:1234", "title": "Invoice", "job": "j-17"}

`device` is mandatory and names a registered device of the account. `target` is one of the offered
targets or missing: the application then decides where the scan goes. `title` is a proposal.
`job` is given if the scan answers a [job](#jobs).

Answer `201`:

    {"id": "s-42", "state": "open", "pages": 0}

### Pages

    PUT /scan/submissions/{id}/pages/{index}?sheet={sheet}
    Content-Type: image/jpeg

    <the picture>

`index` counts the pages from 0 in the order of the document. Sending an index again replaces the
page, so a client repeats a request that failed without asking. `sheet` is the number of the sheet
of paper the page is on, from 0; two pages of one sheet are its front and back. Without `sheet`
every page is a sheet of its own. Answer: `204`.

A page is a picture (`image/jpeg`, `image/png`) or, as the only page of the submission, a finished
`application/pdf`.

### Completing

    POST /scan/submissions/{id}/complete

The pages `0` to `n-1` must be there. The application stores the scan and answers `200`:

    {
      "id": "s-42",
      "state": "completed",
      "pages": 3,
      "results": [{"id": "scriniarius:Document:5678", "label": "Scan 2026-12-20 14:03"}]
    }

`results` names what the application made of the scan; it is empty for a submission that answered a
job, because the person who asked for the scan goes on with the pages in the application.
Completing a completed submission again answers the same; completing a failed or cancelled one
answers `409`.

### State

    GET /scan/submissions/{id}

answers as above; `state` is `open`, `completed`, `failed` (with `message`) or `cancelled`. A
submission is forgotten one hour after it was last touched.

### Cancelling

    DELETE /scan/submissions/{id}

drops an open submission: `204`. If it answered a job, the job fails as cancelled.

## Jobs

A person working in the application asks a scanner of one of their devices to scan. The device
fetches such *jobs* while the client is open:

    GET /scan/devices/{deviceId}/jobs?wait=25

The request is answered at once if a job waits, and after `wait` seconds (at most 55, default 0)
otherwise:

    {
      "jobs": [
        {"id": "j-17", "scanner": "escl:192.168.1.50", "source": "feeder", "duplex": true,
         "resolution": 300, "mode": "color"}
      ]
    }

`source` is `platen` or `feeder`, `mode` is `color`, `gray` or `lineart`. A device whose scanner
cannot do what the job asks for scans as close to it as it can - one side instead of both, gray
instead of line art - and fails the job only if it cannot scan from the source at all. A job that
was delivered belongs to the device and is not delivered again; a job whose answer got lost on the
way is given up by the application as described below. The client asks again as soon as it got an
answer; that is also how the application knows that the device is there. A job nobody fetched
within 30 seconds fails in the application with the hint to open the client on the device.

The client scans and hands the pages in as a submission with `job` set. If it cannot scan:

    POST /scan/jobs/{jobId}/fail

    {"message": "The feeder is empty."}

Answer `204`. The message is shown to the person who asked for the scan. A device that gives up
after it opened a submission for the job says why with `fail`; that drops the submission as well.
The first reason a job failed with stays, so dropping the submission first would fail the job as
cancelled. Failing a failed job again answers `204`, failing a job
whose pages were delivered `409`, and a job the application forgot `404`. A job is given up by the
application 30 minutes after it was fetched.
