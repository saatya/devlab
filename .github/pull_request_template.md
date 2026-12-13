## What
<!-- One or two sentences. Link the issue/ticket. -->

## Why
<!-- The problem this solves. Reviewers judge the change against this. -->

## How I tested it
- [ ] Unit tests added/updated and passing locally
- [ ] Integration tests (if DB/HTTP behaviour changed)
- [ ] Ran it locally / in kind and tried the happy path AND one failure path

## Checklist
- [ ] Small and focused (< ~400 changed lines)
- [ ] No secrets, tokens, kubeconfigs or .env files
- [ ] Input validated; errors return problem+json with a useful message
- [ ] DB migration is backward compatible (expand -> migrate -> contract)
- [ ] Logs/metrics added where on-call would need them
- [ ] Docs/README updated if behaviour changed

## Risk & rollback
<!-- What could break? How do we roll back? (kubectl rollout undo / revert PR) -->
