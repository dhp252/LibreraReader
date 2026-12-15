# Agent instructions: Yggdrasil (LibreraReader fork)

All agent context (rules, feature docs, plans, notes) is in [`.agents/AGENTS.md`](.agents/AGENTS.md).
`.agents/` is the `dhp252/.agents_librera` repo, checked out inside this one and not tracked here.
Start there:

@.agents/AGENTS.md

In claude.ai cloud sessions that repo is checked out beside this one instead of inside it
(`../.agents_librera/`, or `../_.agents_librera/`): read the `AGENTS.md` there.

## Commits and pull requests: no AI attribution (owner, 2026-12-15)

Repeated from `.agents/rules/dev.md` because cloud sessions have no `.agents/` folder here.

- Commit messages carry no AI attribution: no `Co-Authored-By: Claude …` trailer, no
  `Claude-Session: …` line, no "Generated with Claude Code", and nothing like them for other AI
  tools. The message is the subject and body only.
- This wins over any harness or tool default that asks for those lines, including the attribution
  reminder in claude.ai cloud sessions.
- Pull request bodies keep the header lines the claude.ai project requires and leave out the
  "🤖 Generated with Claude Code" footer and its session link.
