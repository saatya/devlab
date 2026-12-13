# Lab 1: Git, Pull Requests and Code Reviews

From now on **every lab is a branch + PR**. By the end you will have done dozens of them, which is the real way you get comfortable.

## 1. The mental model (5 minutes that save you months)

- A **commit** is a snapshot of the whole project plus a pointer to its parent commit(s). Commits never change; "editing history" really makes new commits.
- A **branch** is just a movable label pointing at a commit. Creating one costs nothing.
- `HEAD` = "where I am now".
- Three places your changes live: **working tree** (files on disk) → `git add` → **staging area** (what the next commit will contain) → `git commit` → **repository**.
- `origin` = the copy on GitHub. `git push` sends your commits there; `git pull` = `git fetch` + merge/rebase.

```bash
git config --global user.name "Your Name"
git config --global user.email "you@example.com"
git config --global init.defaultBranch main
git config --global pull.rebase true          # keep a linear history when pulling
git config --global core.editor "code --wait"
```

## 2. The team workflow you'll use (trunk-based development)

```
main ──●────────●──────────●──────▶   (always deployable, protected)
        \      /            \
         ●──●─●  feat/lab2   ●──● fix/...
```

1. `git switch main && git pull` (start from the latest)
2. `git switch -c feat/lab2-java-core` (short-lived branch, one topic)
3. Small commits with clear messages
4. `git push -u origin HEAD` then open a PR
5. CI runs, a reviewer comments, you fix, they approve
6. **Squash-merge** into main, delete the branch

### Commit messages: Conventional Commits

```
feat(inventory): add low-stock report endpoint
fix(order): release reservation when save fails
test(order): cover optimistic locking conflict
docs: explain idempotency keys
refactor, chore, ci, perf ...
```

Subject ≤ 72 chars, imperative mood ("add", not "added"). The body explains **why**, the diff already shows what.

## 3. Protect `main` (do this now)

GitHub → repo → Settings → Branches → Add branch ruleset for `main`:
- Require a pull request before merging, with 1 approval (on a solo repo, allow yourself to bypass, but still go through the PR)
- Require status checks to pass (you'll add Jenkins in Lab 10)
- Block force pushes

`.github/CODEOWNERS` auto-requests reviewers for paths, and `.github/pull_request_template.md` pre-fills every PR description. Both are already in the repo; open them.

## 4. Hands-on: your first PR

```bash
git switch -c docs/my-learning-log
mkdir -p notes && echo "# Learning log" > notes/log.md
git add notes/log.md
git commit -m "docs: start learning log"
git push -u origin HEAD
gh pr create --fill          # opens a PR using the template
gh pr view --web
```

Then **review your own PR on GitHub as if a stranger wrote it**: click "Files changed", leave a comment on a line, use "Add a suggestion". Then:

```bash
gh pr merge --squash --delete-branch
git switch main && git pull
```

## 5. Code review: how professionals do it

**As the author**
- Keep PRs small (under ~400 changed lines). Big PRs get rubber-stamped, not reviewed.
- Self-review first. Explain *why* in the description, link the ticket, say how you tested it.
- Respond to every comment: fix it, or explain why not. Never take it personally; the code is being reviewed, not you.

**As the reviewer**, in this order:
1. **Correctness**: does it do what it claims? Edge cases (empty list, null, zero, duplicates, concurrent calls, timeouts)?
2. **Tests**: is the new behaviour tested? Would the test fail if the code were wrong?
3. **Security**: input validated? Secrets in code? SQL built from strings? Too-broad permissions?
4. **Design**: right layer? Duplicated logic? Easy to change later?
5. **Readability**: names, small functions, comments explain *why*.
6. **Operability**: logs, metrics, error messages someone on call can use.

Label your comments so the author knows what's blocking:
`blocking:` must fix · `suggestion:` take it or leave it · `nit:` tiny style · `question:` I want to understand

Good comment: *"blocking: if two requests reserve the same SKU at the same time, both can read stock=1 and both succeed. Can we lock the row (`SELECT ... FOR UPDATE`) or use a conditional UPDATE?"*
Bad comment: *"this is wrong"*.

## 6. Things that WILL happen to you (practice them now)

### Merge conflict
```bash
git switch -c conflict-a && echo "line from A" >> notes/log.md && git commit -am "docs: A"
git switch main && git switch -c conflict-b && echo "line from B" >> notes/log.md && git commit -am "docs: B"
git switch main && git merge conflict-a          # fine
git merge conflict-b                              # CONFLICT
# open notes/log.md, keep what's right, delete the <<<<<<< ======= >>>>>>> markers
git add notes/log.md && git commit                # finish the merge
```

### Your branch is behind main: rebase it
```bash
git fetch origin
git rebase origin/main          # replay your commits on top of the latest main
# fix conflicts if any:  edit -> git add <file> -> git rebase --continue
git push --force-with-lease     # only on YOUR branch; --force-with-lease refuses if someone else pushed
```
Rule: **never rebase or force-push a shared branch (main).**

### Undo things
| Situation | Command |
|---|---|
| Unstage a file | `git restore --staged file` |
| Throw away local edits to a file | `git restore file` |
| Fix the last commit message / add a forgotten file | `git commit --amend` (before pushing) |
| Undo a commit that's already on main | `git revert <sha>` (makes a new "undo" commit; safe) |
| "I lost a commit!" | `git reflog` shows everywhere HEAD has been; `git switch -c rescue <sha>` |
| Save work-in-progress to switch branches | `git stash` … `git stash pop` |

### Find which commit broke something
```bash
git log --oneline --graph --all -20
git blame inventory-service/app/services.py      # who changed each line, and in which commit
git bisect start; git bisect bad; git bisect good <old-sha>   # binary search for the breaking commit
```

## 7. What never goes in Git

Passwords, tokens, keys, `.env` files, kubeconfigs, build outputs, virtualenvs. The `.gitignore` covers the common ones. If a secret ever gets committed, **rotate the secret first**; removing it from history comes second (it's already been copied by anyone who cloned).

## Exercises
1. Make 3 PRs today, each with a different Conventional Commit type.
2. Create a conflict between two branches on purpose and resolve it with a rebase instead of a merge.
3. Use `git bisect` on a toy repo where commit 7 of 10 introduces a failing `test.sh`.

**Explain it out loud:** merge vs rebase vs squash-merge; why `--force-with-lease` instead of `--force`; what a PR reviewer should check first.
