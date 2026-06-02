# Nac Stacked Message Layout Design

## Goal

The Nac message console should stop using mirrored left/right `Unpacked fields` regions inside both Recv and Send. In smaller windows, the horizontal split makes raw packets and parsed fields too narrow to read.

## Chosen Direction

Use the simplified方案 B: the message console has two direct full-width text boxes.

- Manual parsing: the upper Recv box is the raw hex input/current raw packet; clicking `UnPack` keeps the raw bytes visible and writes the parsed structured fields directly into the lower Send box.
- TCP mode: incoming traffic overwrites the Recv box with the latest parsed received fields; outgoing auto/manual responses overwrite the Send box with the latest parsed structured outgoing fields.
- Existing actions stay in place: `UnPack`, `Send`, `Copy`, `Clear`, response settings, length toggles, TCP/RS232 controls.
- History remains stored for Copy/Clear bookkeeping, but no `#new` card or history card list is shown in the primary reading space.

## Implementation Notes

- Only change `NacPage.kt` layout helpers and call sites.
- Do not change ISO8583 parsing/packing behavior in `NacPageState`.
- Add a small structural test because the project does not currently have Compose screenshot/golden tests.

## Risks

- This is a visual layout change, so automated coverage is limited to source structure and existing state tests.
- If users need deep history browsing later, add an explicit expandable history drawer instead of restoring permanent visible history cards.
