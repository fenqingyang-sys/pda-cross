# Nac Stacked Message Layout Design

## Goal

The Nac message console should stop using mirrored left/right `Unpacked fields` regions inside both Recv and Send. In smaller windows, the horizontal split makes raw packets and parsed fields too narrow to read.

## Chosen Direction

Use the simplified方案 B with history: the message console has two direct full-width panes, and each pane contains a scrollable message card stack.

- Manual parsing: when no history is present, the single Recv/Send pane body is editable for paste/edit input; after messages arrive, each message body remains editable inside the same scrollable pane, not in an extra draft card.
- Clicking `UnPack` on manually pasted raw data keeps the Recv block as raw hex and writes only the parsed structured fields into Send.
- TCP mode: incoming traffic appends an editable Recv history block; outgoing auto/manual responses append an editable Send history block. Newer blocks land below older blocks so the operator can scroll upward to inspect previous traffic.
- Existing actions stay in place: `UnPack`, `Send`, `Copy`, `Clear`, response settings, length toggles, TCP/RS232 controls.
- Each full-width pane renders one scrollable message area with visible spacing/dividers between messages.
- The connection footer uses a fixed height so message append/re-measure cannot temporarily steal vertical space from Recv/Send panes.

## Implementation Notes

- Only change `NacPage.kt` layout helpers and call sites.
- Do not change ISO8583 parsing/packing behavior in `NacPageState`.
- Add a small structural test because the project does not currently have Compose screenshot/golden tests.
- Keep editable history bodies height-stable enough for the weighted parent layout; avoid wrap-height footer behavior.

## Risks

- This is a visual layout change, so automated coverage is limited to source structure and existing state tests.
- Very long polling sessions are still capped by `HISTORY_MAX`; older cards are evicted first after the cap.
