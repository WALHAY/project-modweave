package git.walhay.modweave.api.common

import git.walhay.modweave.domain.common.ResourceConflictException
import git.walhay.modweave.domain.common.ResourceNotFoundException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

@RestControllerAdvice
class GlobalExceptionHandler : ResponseEntityExceptionHandler() {
  @ExceptionHandler(AccessDeniedException::class)
  fun accessDenied(): ProblemDetail =
      ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Access denied")

  @ExceptionHandler(AuthenticationException::class)
  fun authenticationFailed(): ProblemDetail =
      ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Invalid credentials")

  @ExceptionHandler(UpstreamUnavailableException::class)
  fun upstreamUnavailable(e: UpstreamUnavailableException): ProblemDetail =
      ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.message!!)

  @ExceptionHandler(IllegalArgumentException::class)
  fun invalidArgument(e: IllegalArgumentException): ProblemDetail =
      ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.message ?: "Invalid request")

  @ExceptionHandler(ResourceNotFoundException::class)
  fun notFound(): ProblemDetail =
      ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Resource not found")

  @ExceptionHandler(DataIntegrityViolationException::class, ResourceConflictException::class)
  fun conflict(): ProblemDetail =
      ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Request conflicts with existing data")
}
