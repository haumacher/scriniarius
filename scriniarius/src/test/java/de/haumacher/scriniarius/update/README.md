# Database of the oldest version that can be updated

`v1.6.0.sql.gz` is a database made with the application of the tag `v1.6.0`. `TestUpdate` starts the present
application on a copy of it, twice. Everything in it is invented.

| Area | Document | Kind | Date | Other |
|---|---|---|---|---|
| Household | Bill 2025 | invoice | 2025-12-01 | correspondent Example Power, tag Flat, dossier Electricity, customer number 4711, 312.50 EUR |
| Household | Policy | policy | 2024-02-29 | |
| Company | Notice | other | 2025-06-15 | correspondent Exampletown |
| Company | Without a kind | none | 2025-07-01 | |
| Household | Deleted | letter | 2025-01-31 | deleted in a later transaction |

The dossier Electricity has the mark "Customer number 4711" with the correspondent Example Power. The area "Archiv" is the
one a new installation has.

It stays as it is, also when the present version changes: it stands for the installations that are still at 1.6.0. If a later
version becomes the oldest one that can be updated, a database of that version replaces it.

## Making it

1. Check out the tag in a worktree of its own, build it, and start the application on a new database, in the time zone
   Europe/Berlin, which `TestUpdate` sets.
2. In the script console (*Administration - Development*) apply `data.tlscript`, then `delete.tlscript`.
3. Stop the application and export the database, with the H2 version it uses:

   ```bash
   java -cp h2-<version>.jar org.h2.tools.Script -url jdbc:h2:<path>/h2 -user user -script v1.6.0.sql
   ```

4. In the file, replace the name of the computer by `localhost` and remove the row of the table `PASSWORD`; look for
   other personal data, such as the path of a home directory. Then compress it with `gzip -9 -n`.
