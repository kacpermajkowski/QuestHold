# Interface

- Compact, in Polish and English, always dark whatever the system theme, with the components, colors and text sizes of `Design.kt`. Works at 320 dp and with 200% text. Touch areas are at least 48 dp, text contrast 4.5:1.
- Show saved content at once and refresh in the background. A loading bar appears only when nothing is saved. Show the result of an action at once, and after a refusal restore the entry and say why.
- Swiping down at the top of anything that comes from the server refreshes it, but not a form, and never when the same finger scrolled or moved something. The chat refreshes only at the top of the loaded messages.
- One filled button for the main action, tinted ones for useful actions, plain text for rare and destructive ones. In an opened quest the details are on the left and the main action is a circle to tick on the right, pills under it hold the useful ones and the menu the rare and destructive ones. A dashed outline is an empty place to fill.
- Overdue is red and also has text or a clock, never color alone.
- Each person has one color, the same on every device.
- Explain the effect before confirming. Ask only when the action has one that is not obvious. Warn before unsaved changes are lost.
- Back closes the keyboard, panel and details first, then returns the board from Given or Archive to Quests, the calendar to Today and the people bar to this person.
- The form is one card with the person, the time and the title. Changing the person keeps what was typed and never widens the audience.
- Every gesture also works without dragging and in TalkBack.
