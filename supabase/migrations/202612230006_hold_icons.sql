-- A Hold icon is an emoji or a small picture: 'img:' and URL-safe base64 of at most 15 kB.
-- Like the name and description, it is readable by the server, so an invite can show it before joining.
alter table qh_private.holds drop constraint holds_icon_check;
alter table qh_private.holds add constraint holds_icon_check
  check(length(icon)<=12 or (length(icon)<=20004 and icon ~ '^img:[A-Za-z0-9_-]+$'));
