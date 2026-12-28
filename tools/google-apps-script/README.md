# Obsidian report receiver

`obsidian-report-ingest.gs` is bound to the private spreadsheet `Obsidian — Reportes de errores`. It accepts a bounded JSON POST, appends one row to `Reportes`, and stores the complete generated diagnostic TXT as a private file in the deploying Google account's Drive.

## Deployment

1. Open the bound Apps Script project: https://script.google.com/u/0/home/projects/1yuyEU6kazRXSOXCo0l32nTmuInBBny-_c-bQl7zKAL88JnPLV_Hwas5k/edit
2. Deploy it as a web app, running as the deploying account.
3. The app cannot authenticate each player with that Google account. The receiver therefore needs anonymous web-app access. Treat the `/exec` URL as a publicly callable ingestion endpoint; the URL is not an authentication secret. The script limits payload size, daily requests, duplicate IDs, and spreadsheet formula injection, but those controls do not prevent all abuse or quota exhaustion.
4. Put the resulting HTTPS `/exec` URL in `OBSIDIAN_REPORTS_ENDPOINT` when building the Android app. Never add Google credentials or an API key to the APK.

The in-app first-use consent explains that the complete generated diagnostic TXT is sent. Consent is requested again after this payload change. The TXT includes complete retained Obsidian event logs, the full current and latest archived game logs, and full recent native crash reports (up to two); it does not read Android's global logcat, which normal apps cannot access. Per-source size limits fail visibly rather than truncating logs. The report applies existing redactions for tokens, email addresses, and private paths; remaining server addresses or game text may still appear. The spreadsheet and Drive report files are not shared publicly by this script.

## Payload

Schema version 1 contains the existing `spreadsheet_summary` fields and the complete generated diagnostic TXT (up to 8 MiB). The Android client rejects oversized reports explicitly instead of silently truncating them. The sheet receives the summary and a private Drive link to the full TXT. The response returns JSON. Apps Script ContentService may redirect the response body to `script.googleusercontent.com`; `ReportUploader` follows that response as HTTPS GET after posting.

The web app has been deployed to execute as the owner with anonymous access so devices without Google accounts can submit reports. Its endpoint is callable by anyone; it is not an authentication secret. The receiver has an application-level cap of **200 accepted reports per UTC day across all devices**; this is a custom safeguard, not a per-device quota. Google Apps Script and Sheets quotas can change and may interrupt intake. The current Google consumer quota page lists 250 files created per day for Drive; this is only a reference point and does not guarantee that account quota is available or that every report operation maps one-to-one to that quota.

## Official references (consulted 2026-11-01)

- **Web Apps** — Google Apps Script — https://developers.google.com/apps-script/guides/web?hl=en — documents `doPost`, POST event data, web-app deployment and execution identity. It does not prove this project's deployment or payload processing works.
- **Web apps and API executables manifest resource** — Google Apps Script — https://developers.google.com/apps-script/manifest/web-app-api-executable?hl=en — documents `ANYONE_ANONYMOUS` and execute-as choices. It does not establish that anonymous access is safe or prevent abuse.
- **Cuotas para los servicios de Google** — Google Apps Script — https://developers.google.com/apps-script/guides/services/quotas?hl=es-419 — documents quotas and that limits can change. It does not guarantee capacity for a production reporting service.
- **Method: spreadsheets.values.append** — Google Sheets API — https://developers.google.com/workspace/sheets/api/reference/rest/v4/spreadsheets.values/append — documents the append-row model used here. This Apps Script uses `SpreadsheetApp.appendRow` instead of calling this REST method directly; the reference is architectural context, not proof of this script's behavior.

Quota reference rechecked 2026-11-03: **Quotas for Google Services** — Google Apps Script — https://developers.google.com/apps-script/guides/services/quotas — lists current per-user daily quotas (including Drive files created) and notes that quotas can change. It does not establish remaining quota for the deploying Google account or prove successful report ingestion.

## Limpieza manual de reportes

El proyecto Apps Script incluye `ReportMaintenance.gs` con dos funciones:

- `previewObsidianReportCleanup()` informa cuántas filas y TXT coincidentes afectaría, sin modificar nada.
- `clearObsidianReportsNow()` vacía las filas de datos de `Reportes` (conserva encabezados y formato), manda a la papelera de Drive únicamente los archivos llamados `Obsidian-reporte-<id>.txt` y reinicia el contador de 48 horas si la retención automática está habilitada.
- `enableObsidian48HourReportCleanup()` instala un único trigger horario y arranca el reloj de retención sin borrar datos al configurarlo.
- `checkObsidian48HourReportCleanup()` se ejecuta automáticamente; cuando se cumplen 48 horas desde la última limpieza correcta, vacía las filas y manda esos TXT a la papelera. Actualiza el reloj sólo si terminó correctamente.

Para limpiar a mano, abre el proyecto de Apps Script, ejecuta primero `previewObsidianReportCleanup()` y después `clearObsidianReportsNow()`. Los TXT se pueden restaurar desde la papelera. La limpieza manual y la automática usan el mismo bloqueo de Apps Script que el receptor para no interferir con una carga concurrente. Para activar la retención automática, ejecuta una sola vez `enableObsidian48HourReportCleanup()` con la cuenta propietaria del script. El primer borrado no ocurre durante la configuración; el intervalo comienza al habilitarlo o desde la última limpieza correcta, manual o automática. Para detenerla, elimina únicamente el trigger `checkObsidian48HourReportCleanup` en la pantalla de activadores de Apps Script.

El trigger revisa cada hora y sólo limpia tras 48 horas completas. Apps Script puede retrasar o distribuir la hora de ejecución; por tanto, 48 horas es el umbral y no una garantía de ejecución en un minuto exacto. Los TXT se mueven a la papelera, no se purgan definitivamente. La búsqueda se limita a los nombres `Obsidian-reporte-<id>.txt`; no toca otros archivos de Drive ni el código del receptor.

Activación verificada el 2026-11-08: el trigger `checkObsidian48HourReportCleanup` aparece como horario (`Hour timer`, `Every hour`) junto al trigger existente `checkObsidianReleaseForReportCleanup`; la primera limpieza quedó programada no antes del 2026-11-10 20:55:37 America/Tijuana. La ejecución de configuración terminó correctamente y confirmó que no borró datos.

`enableObsidianReleaseCleanup()` instala una vigilancia cada 15 minutos sobre las releases publicadas de `Gruktoolz/obsidian-better-together` que tengan un APK cargado. Registra la release actual como base **sin borrar nada**. Cuando aparece una release nueva, `checkObsidianReleaseForReportCleanup()` manda a la papelera los TXT anteriores y vacía las filas de versiones anteriores. Conserva los reportes de la versión recién publicada. Procesa hasta 100 TXT por ejecución y continúa en la siguiente si quedan más; solo marca la release como procesada tras completar la limpieza. Si la API de GitHub responde 403, el script usa el feed Atom público y verifica que esa release tenga un APK en la lista de assets; si tampoco puede comprobarlo, no modifica reportes. El seguimiento usa Script Properties y un único trigger, sin webhook público ni clave en el APK.

El receptor compara `summary.app_version` con la versión más reciente registrada por el seguimiento. Si difiere, devuelve una respuesta exitosa marcada `ignored` y no guarda el TXT ni agrega una fila; el cliente no debe reintentar ese reporte obsoleto.

Estado al 2026-11-04: despliegue web versión 11 conserva la URL existente e incluye el filtro de entrada para versiones antiguas. El trigger `checkObsidianReleaseForReportCleanup` está instalado cada 15 minutos y tiene `0.3.0-alpha.172` como línea base. La vigilancia periódica no es instantánea; puede haber una ventana de hasta aproximadamente 15 minutos antes de detectar una nueva release.

Una release sin APK, una etiqueta Git sin release y un borrador no activan la limpieza. La papelera de Drive no se vacía automáticamente.

Documentación oficial comprobada el 2026-11-03: [Drive `File.setTrashed`](https://developers.google.com/apps-script/reference/drive/file) mueve un archivo a la papelera y requiere permiso de Drive; [Range.clearContent](https://developers.google.com/apps-script/reference/spreadsheet/range#clearContent()) borra valores y conserva el formato; [LockService](https://developers.google.com/apps-script/reference/lock/lock-service) evita que la limpieza y `doPost` modifiquen los reportes a la vez. Estas referencias describen las APIs, no confirman que se haya ejecutado la limpieza.

Referencias verificadas el 2026-11-04: [Apps Script, triggers instalables](https://developers.google.com/apps-script/guides/triggers/installable) respalda la ejecución periódica bajo la cuenta creadora; no promete el minuto exacto ni que GitHub esté disponible. [GitHub, List releases](https://docs.github.com/en/rest/releases/releases#list-releases) expone releases publicadas y sus assets, incluidas pre-releases; no demuestra que el APK sea instalable. [DriveApp.searchFiles](https://developers.google.com/apps-script/reference/drive/drive-app#searchfilesparams) usa el campo `title` de Drive API v2, no `name` de v3. [RangeList.clearContent](https://developers.google.com/apps-script/reference/spreadsheet/range-list#clearcontent) conserva formato; no recupera filas automáticamente si se vacían por error.

Referencias revisadas el 2026-11-08 para la retención automática: [Installable Triggers — Apps Script](https://developers.google.com/apps-script/guides/triggers/installable) respalda los activadores horarios y advierte que el reloj puede variar; no ofrece una garantía de SLA de 48 horas. [Class ClockTriggerBuilder — Apps Script](https://developers.google.com/apps-script/reference/script/clock-trigger-builder.html) respalda `everyHours(1)`; no demuestra que cada ejecución se cumpla puntualmente. [Class File — Apps Script](https://developers.google.com/apps-script/reference/drive/file) respalda `setTrashed(true)` como movimiento recuperable a la papelera; no purga permanentemente. [Class LockService — Apps Script](https://developers.google.com/apps-script/reference/lock/lock-service) respalda el bloqueo compartido para evitar carreras con el receptor; no demuestra por sí solo que la ejecución externa haya tenido éxito. Se eligió Apps Script en vez de infraestructura externa porque el receptor, la hoja, el almacenamiento y el bloqueo existentes ya viven allí; una política de retención de Google Workspace/Vault requeriría otra configuración de cuenta y no limpia las filas de esta hoja.

## Usuarios, avisos, resumen, errores, acciones y compatibilidad (2026-12-11)

`obsidian-users.gs` es un segundo archivo del mismo proyecto (se llama «Usuarios») y añade esas pestañas a la hoja; la versión **desplegada** (versión 16) es la fuente de verdad del receptor: `obsidian-report-ingest.gs` de esta carpeta es una copia vieja y NO incluye las tres líneas de `doPost` que llaman a `obsidian-users.gs` (están descritas en la cabecera de ese archivo). Para reponerlo en un proyecto nuevo: pegar `obsidian-users.gs`, hacer esos tres cambios y ejecutar `prepararHoja()` una vez (crea las pestañas, siembra las reglas y el panel e instala el disparador de «Acciones» cada 10 minutos); luego desplegar una versión nueva. Pruebas: `node tools/google-apps-script/test_users.js`. Detalle de cada pestaña: `obsidian/modulos/usuarios.md`.
