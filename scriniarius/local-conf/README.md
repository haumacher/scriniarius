# Configuration of this installation

Every `*.config.xml` in this folder is loaded when the application is started from this
checkout, after the configuration of the application. Nothing in here but this file and the
`*.template` files is under version control.

The start with Maven (`.mvn/jvm.config`) and the Eclipse launch *Start Scriniarius* point the
variable `tl_autoconf_dir` at this folder. Two things follow from that:

- The files are typed configurations (services). Configuration variables (aliases) cannot be
  set here; they go to `../local.conf.xml` (see `../local.conf.xml.template`).
- What the Service Editor of the running application saves is written to this folder as well,
  not to `src/main/webapp/WEB-INF/autoconf`. A change of a service that belongs to the
  application is moved there by hand.

## A language model

Copy `llm.config.xml.template` to `llm.config.xml`, adapt it and restart the application.

A key is never written into a configuration. The configuration names the secret, and the
secret is the content of the file of that name in `~/.top-logic/secrets` (or an environment
variable of that name), e.g. `~/.top-logic/secrets/tl_local_llm_api_key`.
