# Task Graph

Task Graph registers JSON Task Cards in `tasks/` and validates dependencies between Tasks.

Run the scripts from the repository root with Node.js. To override `./tasks`, pass `--tasks-dir` with your directory path to each command except the linter.

## Register a Task

Follow the [Task Card example](references/task-card.example.json). Give each Task one Goal and a sequence of Steps. Each Task must be independently deployable once its prerequisites are complete. Include at least one Verification for the Task and for each Step.

```sh
# Create the default Task directory before first use.
mkdir -p tasks

# Skip ID generation if the user supplied an ID.
node scripts/clickup/task-graph/scripts/issue-task-id.mjs

# Save the source card outside tasks/ with that ID. Set its path here.
card=./task-card.json
node scripts/clickup/task-graph/scripts/lint-task.mjs "$card"

# Fix lint errors first. For direct prerequisites, append --depends-on followed by their IDs.
node scripts/clickup/task-graph/scripts/add-task.mjs register "$card"
node scripts/clickup/task-graph/scripts/validate-tasks.mjs
```

## Add a dependency

Only use `add-task.mjs` to change `depends_on`. List direct prerequisites once. Exclude self-references and cycles.

```sh
# Set TASK_ID and DEPENDENCY_ID to the Task and its prerequisite.
node scripts/clickup/task-graph/scripts/add-task.mjs dependency "${TASK_ID:?}" "${DEPENDENCY_ID:?}"
node scripts/clickup/task-graph/scripts/validate-tasks.mjs
```

## Complete a Task

Verify each Step and mark it `done` before starting the next one.
Mark the Task `done` only after all Steps and Task-level Verifications pass.
