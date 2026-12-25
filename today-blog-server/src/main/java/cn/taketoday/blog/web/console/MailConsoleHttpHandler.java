package cn.taketoday.blog.web.console;

import cn.taketoday.blog.mail.Mail;
import cn.taketoday.blog.mail.MailQueueService;
import cn.taketoday.blog.model.form.MailConditionForm;
import cn.taketoday.blog.web.Pageable;
import cn.taketoday.blog.web.Pagination;
import cn.taketoday.blog.web.interceptor.RequiresBlogger;
import infra.http.HttpStatus;
import infra.persistence.Page;
import infra.web.annotation.DELETE;
import infra.web.annotation.GET;
import infra.web.annotation.POST;
import infra.web.annotation.PathVariable;
import infra.web.annotation.RequestMapping;
import infra.web.annotation.ResponseStatus;
import infra.web.annotation.RestController;
import lombok.RequiredArgsConstructor;

@RequiresBlogger
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/console/mails")
class MailConsoleHttpHandler {

  private final MailQueueService mailQueueService;

  @GET
  public Pagination<Mail> list(MailConditionForm form, Pageable pageable) {
    Page<Mail> page = mailQueueService.pagination(form, pageable);
    return Pagination.from(page);
  }

  @POST("/{id}/retry")
  public void retry(@PathVariable long id) {
    mailQueueService.retry(id);
  }

  @DELETE("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable long id) {
    mailQueueService.delete(id);
  }
}
