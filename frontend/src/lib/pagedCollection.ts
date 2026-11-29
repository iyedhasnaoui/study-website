import { apiClient } from './apiClient'

// Keep existing screens complete while each server request does bounded work.
export async function getPagedCollection<T>(url: string, params: Record<string, unknown> = {}): Promise<T[]> {
  const result: T[] = []
  for (let page = 0; page <= 100000; page++) {
    const response = await apiClient.get<T[]>(url, { params: { ...params, page, size: 50 } })
    if (response.data.length === 0) return result
    result.push(...response.data)
  }
  throw new Error('Too many results. Please narrow your filters.')
}
