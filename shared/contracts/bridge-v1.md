# Native bridge v1

Web pages call `CampusTransport.send(channel, path, body, id)`; channel is `data` or `native`.
Android keeps the existing `Android.api(path, JSON.stringify(body), id)` / `Native.api` contract.
iOS sends `{version:1, channel, path, body:{}, id}` to `webkit.messageHandlers.campus`.
Both return `window.__api(id, {ok:true, data:...})` or `{ok:false, kind, error}`.
A missing transport or synchronous send failure rejects the page Promise and clears its pending request.
Never interpolate unescaped request IDs or responses into executable JavaScript.

The initial iOS client accepts only the bundled main frame. It supports `/status`, `/timetable`,
`/customCourses`; all other routes return `unsupported`. `bound:false` and `offlineDemo:true`
explicitly distinguish the fixture from a real account. The app hides unimplemented tabs and disables
editing in this mode. No login, credentials, balance queries, notifications, or widgets are implemented yet.

Timetable slots: `courseName`, `teacher`, `classroom` are strings; `weekday` is 1–7 (Monday first),
`start`/`end` are inclusive period numbers 1–12, `weeks` is a list of semester week numbers.
Term start uses YYYY-MM-DD in Asia/Shanghai; the demo opens at week 1 regardless of the device date.
See ../fixtures/offline-timetable.json for synthetic data. Do not add captured credentials or personal data.
