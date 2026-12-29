package io.lyghtkit.workflow.change;

import io.lyghtkit.workflow.infra.Github;
import io.lyghtkit.workflow.infra.Workspace;

public record ReadyChange(Workspace workspace) {
  public String execute(String selector) throws Exception {
    var github = Github.select(workspace, selector);
    var change = github.change();
    var pr = github.changePullRequest();
    if (pr.merged())
      throw new IllegalStateException(
          pr.mergedMessage(change.id())
              + " 병합 후 검증과 정리를 계속하려면 workflow change finish "
              + change.id()
              + " 명령을 실행하세요.");
    pr.requireOpen();
    workspace.verify(change);
    github.rememberPullRequest(pr);
    return github.gh("ready", pr.id());
  }
}
