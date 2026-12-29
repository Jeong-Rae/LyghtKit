package io.lyghtkit.workflow.infra;

import static io.lyghtkit.workflow.infra.Workspace.JSON;

import com.google.gson.JsonParser;
import io.lyghtkit.workflow.domain.Change;
import java.nio.file.*;
import java.util.*;

public record Github(Workspace w, Change change, String repo) {
  private static final String PR_FIELDS =
      "number,state,headRefName,headRefOid,baseRefName,title,body,isDraft,isCrossRepository,reviewDecision,author,mergeCommit";

  public static Github current(Workspace w) throws Exception {
    return forChange(w, w.current());
  }

  public static Github forChange(Workspace w, Change c) throws Exception {
    if ("drop".equals(c.decision()))
      throw new IllegalStateException("폐기한 Change입니다. 유지하려면 change keep을 실행하세요.");
    return new Github(w, c, repository(w));
  }

  public static Github select(Workspace w, String selector) throws Exception {
    if (selector == null) return current(w);

    var local = w.findByIdOrBranch(selector);
    if (local != null) return forChange(w, local);

    var repo = repository(w);
    var reference = selector.matches("#[0-9]+") ? selector.substring(1) : selector;
    Progress.step(reference + " PR 조회");
    var pr = resolveSelector(w, repo, reference);
    var id = Change.idFromPullRequestTitle(pr.title());
    var localChange = w.findByIdOrBranch(id);
    if (localChange == null) {
      if (pr.merged() && Boolean.FALSE.equals(pr.isCrossRepository()))
        throw new IllegalStateException(
            pr.mergedMessage(id)
                + " 로컬 Change 기록이 없습니다. 추가 작업은 workflow change id로 새 ID를 발급받아 시작하세요.");
      throw new IllegalStateException("로컬 Change 기록이 없습니다. workflow space list로 작업 공간을 확인하세요.");
    }
    var hub = forChange(w, localChange);
    hub.validateAssociation(pr);
    return new Github(w, hub.change.linkPullRequest(pr.number()), repo);
  }

  private static PullRequest resolveSelector(Workspace w, String repo, String reference)
      throws Exception {
    if (!Change.isValidId(reference) || reference.matches("[0-9]+"))
      return lookup(w, repo, reference);
    var exact = findByHead(w, repo, reference);
    if (exact != null) return exact;

    var candidate = findByHead(w, repo, Change.branchFor(reference));
    if (candidate == null || !reference.equals(Change.idFromPullRequestTitle(candidate.title())))
      throw new IllegalArgumentException(
          "지정한 PR 번호 또는 브랜치를 확인하세요. workflow space list로 Change ID를 확인하세요.");
    return candidate;
  }

  public PullRequest changePullRequest() throws Exception {
    var number = change.prNumber();
    if (number == null) return pr();
    Progress.step("PR #" + number + " 조회");
    return pullRequest(number);
  }

  public void rememberPullRequest(PullRequest pr) throws Exception {
    var stored = w.get(change.id());
    var linked = stored.linkPullRequest(pr.number());
    if (!linked.equals(stored)) w.save(linked);
  }

  public PullRequest squashMerge(PullRequest pr) throws Exception {
    Progress.step("PR #" + pr.id() + " 병합 권한 확인");
    requireMergeApproval(pr);
    Progress.step("PR #" + pr.id() + " CI 결과 확인");
    rejectFailedChecks(pr);
    gh(
        "merge",
        pr.id(),
        "--squash",
        "--match-head-commit",
        pr.headRefOid(),
        "--subject",
        pr.title());

    Progress.step("PR #" + pr.id() + " 병합 결과 확인");
    var merged = pullRequest(pr.number());
    merged.verifyMergeOf(pr);
    return merged;
  }

  public String gh(String... args) throws Exception {
    String action =
        switch (args[0]) {
          case "merge" -> "스쿼시 병합";
          case "ready" -> Arrays.asList(args).contains("--undo") ? "초안으로 전환" : "리뷰 준비 상태로 전환";
          case "close" -> "닫기";
          case "reopen" -> "다시 열기";
          case "edit" -> "수정";
          case "diff" -> "변경 내용 조회";
          default -> null;
        };
    if (action != null) Progress.step("PR #" + args[1] + " " + action);
    if (args[0].equals("create")) Progress.step(change.branch() + " 초안 PR 생성");
    return runPr(w, repo, args);
  }

  private static String runPr(Workspace w, String repo, String... args) throws Exception {
    var cmd = new ArrayList<>(List.of("gh", "pr"));
    cmd.addAll(List.of(args));
    cmd.addAll(List.of("--repo", repo));
    return w.cmd.exec(cmd.toArray(String[]::new));
  }

  public String api(String path, String... args) throws Exception {
    var cmd = new ArrayList<>(List.of("gh", "api", "repos/" + repo + "/" + path));
    cmd.addAll(List.of(args));
    return w.cmd.exec(cmd.toArray(String[]::new));
  }

  public PullRequest pr() throws Exception {
    var result = find();
    if (result == null) throw new IllegalStateException("PR을 찾을 수 없습니다");
    return result;
  }

  public PullRequest find() throws Exception {
    Progress.step(change.branch() + " PR 조회");
    var found = findByHead(w, repo, change.branch());
    return found == null ? null : validateIdentity(found);
  }

  private static PullRequest findByHead(Workspace w, String repo, String branch) throws Exception {
    var pr =
        JSON.fromJson(
            runPr(
                w, repo, "list", "--state", "all", "--limit", "1", "--head", branch, "--json",
                PR_FIELDS),
            PullRequest[].class);
    if (pr.length == 0) return null;
    var found = pr[0];
    if (!branch.equals(found.headRefName())) throw new IllegalArgumentException("PR과 Change 불일치");
    return found;
  }

  public String number() throws Exception {
    var p = pr();
    p.requireOpen();
    return p.id();
  }

  public String body(String file) throws Exception {
    String value = Files.readString(w.cmd.cwd().resolve(file));
    if (value.isBlank()) throw new IllegalArgumentException("빈 본문");
    return value;
  }

  public String title(String text) {
    if (text.isBlank() || text.lines().count() != 1 || text.contains("\n") || text.contains("\r"))
      throw new IllegalArgumentException("제목을 확인하세요");
    return change.pullRequestTitle(text);
  }

  public String description(String file) throws Exception {
    return change.goalLine() + "\n\n" + body(file);
  }

  public void push() throws Exception {
    Progress.step(change.branch() + " 커밋 게시");
    w.cmd.git("push", "origin", "HEAD:refs/heads/" + change.branch());
  }

  private PullRequest pullRequest(int number) throws Exception {
    var pr = lookup(w, repo, Integer.toString(number));
    if (pr.number() != number) throw new IllegalArgumentException("PR 번호 불일치");
    validateAssociation(pr);
    return pr;
  }

  private void requireMergeApproval(PullRequest pr) throws Exception {
    if (pr.approved()) return;
    boolean canMergeOwnPullRequest = pr.isReadyWithoutReviewDecision() && isOwnerAndAuthor(pr);
    if (!canMergeOwnPullRequest) throw new IllegalStateException("리뷰 승인이 필요합니다");
  }

  private boolean isOwnerAndAuthor(PullRequest pr) throws Exception {
    var viewerId = w.cmd.exec("gh", "api", "user", "--jq", ".node_id");
    if (!pr.authoredBy(viewerId)) return false;

    var ownerId = w.cmd.exec("gh", "api", "repos/" + repo, "--jq", ".owner.node_id");
    return viewerId.equals(ownerId);
  }

  private void rejectFailedChecks(PullRequest pr) throws Exception {
    if (!hasChecks(pr)) return;

    var response = gh("checks", pr.id(), "--json", "name,bucket");
    var checks = JsonParser.parseString(response).getAsJsonArray();
    var failed = new ArrayList<String>();
    for (var result : checks) {
      var check = result.getAsJsonObject();
      if ("fail".equals(check.get("bucket").getAsString()))
        failed.add(check.get("name").getAsString());
    }
    if (!failed.isEmpty())
      throw new IllegalStateException("실패한 CI 검사: " + String.join(", ", failed));
  }

  private boolean hasChecks(PullRequest pr) throws Exception {
    // gh pr checks exits with an error when there are no checks.
    var response = gh("view", pr.id(), "--json", "headRefOid,statusCheckRollup");
    var snapshot = JsonParser.parseString(response).getAsJsonObject();
    var head = snapshot.get("headRefOid").getAsString();
    if (!pr.headRefOid().equals(head)) throw new IllegalStateException("PR의 최신 커밋을 다시 확인하세요");

    var checks = snapshot.getAsJsonArray("statusCheckRollup");
    return !checks.isEmpty();
  }

  private static String repository(Workspace w) throws Exception {
    var remote = w.cmd.git("config", "--get", "remote.origin.url");
    var repo =
        remote
            .replaceFirst("^(https://github.com/|git@github.com:|ssh://git@github.com/)", "")
            .replaceFirst("[.]git$", "");
    if (remote.equals(repo) || !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))
      throw new IllegalArgumentException("GitHub origin을 확인하세요");
    return repo;
  }

  private static PullRequest lookup(Workspace w, String repo, String selector) throws Exception {
    var pr =
        JSON.fromJson(
            w.cmd.exec("gh", "pr", "view", "--repo", repo, "--json", PR_FIELDS, "--", selector),
            PullRequest.class);
    if (pr == null || !pr.matchesSelector(selector))
      throw new IllegalArgumentException("지정한 PR 번호 또는 브랜치를 확인하세요");
    return pr;
  }

  private void validateAssociation(PullRequest pr) throws Exception {
    validateIdentity(pr);
    change.verifyPullRequestNumber(pr.number());

    var branch = pr.headRefName();
    if (change.branch().equals(branch)) return;

    w.cmd.git("check-ref-format", "refs/heads/" + branch);
    boolean belongsToAnotherChange =
        w.all().stream().anyMatch(other -> other.branch().equals(branch));
    if (belongsToAnotherChange) throw new IllegalArgumentException("다른 Change의 브랜치입니다");
  }

  private PullRequest validateIdentity(PullRequest pr) {
    if (pr.number() <= 0
        || !Boolean.FALSE.equals(pr.isCrossRepository())
        || pr.headRefName() == null
        || !change.matchesPullRequest(pr.title(), pr.body()))
      throw new IllegalArgumentException("PR과 Change 불일치");
    return pr;
  }

  public record PullRequest(
      int number,
      String state,
      String headRefName,
      String headRefOid,
      String baseRefName,
      String title,
      String body,
      Boolean isDraft,
      Boolean isCrossRepository,
      String reviewDecision,
      Author author,
      Commit mergeCommit) {
    public String id() {
      return Integer.toString(number);
    }

    public boolean matchesSelector(String selector) {
      return selector.equals(id()) || selector.equals(headRefName);
    }

    public boolean open() {
      return "OPEN".equals(state);
    }

    public boolean merged() {
      return "MERGED".equals(state);
    }

    public String mergedMessage(String changeId) {
      return "Change " + changeId + "의 PR이 이미 병합되었습니다(PR #" + number + ").";
    }

    public void requireOpen() {
      if (!open()) throw new IllegalStateException("열린 PR이 필요합니다");
    }

    public boolean approved() {
      return isReady() && "APPROVED".equals(reviewDecision);
    }

    public boolean isReadyWithoutReviewDecision() {
      return isReady() && "".equals(reviewDecision);
    }

    public boolean authoredBy(String accountId) {
      return !accountId.isBlank() && author != null && accountId.equals(author.id());
    }

    public String squashCommit() {
      if (!merged() || mergeCommit == null) throw new IllegalStateException("병합 결과를 확인하세요");
      return mergeCommit.oid();
    }

    public void verifyMergeOf(PullRequest original) {
      boolean sameHead =
          headRefOid.equals(original.headRefOid) && headRefName.equals(original.headRefName);
      boolean sameTarget = baseRefName.equals(original.baseRefName);
      if (!merged() || number != original.number || !sameHead || !sameTarget)
        throw new IllegalStateException("병합 결과를 확인하세요");
    }

    private boolean isReady() {
      return open() && Boolean.FALSE.equals(isDraft);
    }
  }

  public record Commit(String oid) {}

  public record Author(String id) {}
}
