import { ref } from 'vue'
import { defineStore } from 'pinia'
import type { DictItem } from '@/types'

/**
 * 字典缓存（tasks 1.5.5）。
 *
 * <p>字典（角色、区域、状态、标签分类）在一次会话内几乎不变，每个下拉都去请求一次
 * 是纯浪费，且会出现「同一屏里两个下拉的选项不一样」——因为其中一个请求还没回来。
 * 因此这里按 `key` 缓存 Promise 而不是结果：并发调用共享同一次请求。
 */
export const useDictStore = defineStore('dict', () => {
  const cache = new Map<string, Promise<DictItem[]>>()
  const items = ref<Record<string, DictItem[]>>({})

  async function load(key: string, loader: () => Promise<DictItem[]>): Promise<DictItem[]> {
    const cached = cache.get(key)
    if (cached) {
      return cached
    }

    const pending = loader()
      .then((list) => {
        items.value[key] = list
        return list
      })
      .catch((err) => {
        // 失败要把缓存删掉，否则一次网络抖动会让这个字典在整个会话里都为空
        cache.delete(key)
        throw err
      })

    cache.set(key, pending)
    return pending
  }

  /** 手动失效某个字典键（数据变更后由调用方触发；参数页已于 v3.13 裁撤） */
  function invalidate(key: string): void {
    cache.delete(key)
    delete items.value[key]
  }

  function clear(): void {
    cache.clear()
    items.value = {}
  }

  return { items, load, invalidate, clear }
})
