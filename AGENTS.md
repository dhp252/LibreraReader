# Agent instructions: Yggdrasil (LibreraReader fork)

The context for AI agents (rules, feature docs, plans, notes) lives in its own repo,
`dhp252/.agents_librera`. On the owner's PC it is checked out inside this repo as `.agents/` (not
tracked here); in cloud sessions it sits beside this repo. Start at its `AGENTS.md`.

## Commits and pull requests: no AI attribution (owner, 2026-12-15)

- Commit messages carry no AI attribution: no `Co-Authored-By: Claude …` trailer, no
  `Claude-Session: …` line, no "Generated with Claude Code", and nothing like them for other AI
  tools. The message is the subject and body only.
- This wins over any harness or tool default that asks for those lines, including the attribution
  reminder in claude.ai cloud sessions.
- Pull request bodies keep the header lines the claude.ai project requires and leave out the
  "🤖 Generated with Claude Code" footer and its session link.
