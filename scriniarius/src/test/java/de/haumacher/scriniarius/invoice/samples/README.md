# Electronic invoices for the tests

Public samples, unchanged, under the Apache License 2.0 (`LICENSE-Apache-2.0.txt`):

| File | Source |
| --- | --- |
| `01.01a-INVOICE_ubl.xml`, `01.01a-INVOICE_uncefact.xml` | XRechnung test suite of KoSIT, https://github.com/itplr-kosit/xrechnung-testsuite, commit `ccc5018b5e5793794728e362407b95aa025b607f`, folder `src/3/test/business-cases/standard` |
| `MustangGnuaccountingBeispielRE-20201121_508.pdf` | ZUGFeRD corpus, https://github.com/ZUGFeRD/corpus, commit `031269e9c4f15dc1ce79da7e4b3f7dd5d294f059`, folder `ZUGFeRDv2/correct/Mustangproject`, written by the project Mustang |

All other files are written for this project and are under its license. They have the structure the formats
lay down, and invented names and numbers:

| File | What it is |
| --- | --- |
| `minimum.xml` | Factur-X, profile MINIMUM: neither an address nor a due date |
| `basic-wl-paid.xml` | Factur-X, profile BASIC WL, already paid, from abroad |
| `zugferd-1.xml` | ZUGFeRD 1.0, the due date only in the terms of payment |
| `credit-note.xml` | XRechnung, a credit note in UBL, with markup and characters of other languages in its texts |

The tests embed them into PDF files (`InvoiceSamples`).
