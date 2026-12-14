alter table qh_private.receipts
  drop constraint receipts_reaction_check,
  add constraint receipts_reaction_check check (reaction in (
    '👍','❤️','😂','🎉','😮','😢','🔥','👏','🙏','👀',
    '✅','💪','🤔','😍','😅','👎','💯','🚀','🥳','😡'
  ));
