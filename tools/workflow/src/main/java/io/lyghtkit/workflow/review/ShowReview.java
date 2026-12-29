package io.lyghtkit.workflow.review;

import io.lyghtkit.workflow.infra.Github;
import io.lyghtkit.workflow.infra.Progress;

public record ShowReview(Github hub) {
  public String execute() throws Exception {
    var p = hub.pr();
    var id = p.id();
    Progress.step("PR #" + id + " CI 결과와 리뷰 의견 조회");
    return io.lyghtkit.workflow.infra.Workspace.JSON.toJson(p)
        + "\n"
        + hub.gh("view", id, "--json", "statusCheckRollup,reviews,comments,reviewDecision")
        + "\n"
        + hub.api("pulls/" + id + "/comments", "--paginate")
        + "\n"
        + hub.gh("diff", id);
  }
}
