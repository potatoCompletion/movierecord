import { isApiError } from '../../api/http';

/**
 * 400 VALIDATION_FAILED 의 errors[] 를 필드별 문구로 묶는다. 서버 검증이 최종 판단이므로 서버 문구를 그대로 보여 준다.
 * 알려진 필드의 오류가 하나도 없으면 null(폼 수준 오류로 다룬다).
 */
export function fieldErrorsFrom<F extends string>(
  error: unknown,
  fields: readonly F[],
): Partial<Record<F, string[]>> | null {
  if (!isApiError(error) || error.problem?.code !== 'VALIDATION_FAILED') return null;
  const result: Partial<Record<F, string[]>> = {};
  let found = false;
  for (const violation of error.problem.errors ?? []) {
    const field = fields.find((candidate) => candidate === violation.field);
    if (!field) continue;
    result[field] = [...(result[field] ?? []), violation.message];
    found = true;
  }
  return found ? result : null;
}
