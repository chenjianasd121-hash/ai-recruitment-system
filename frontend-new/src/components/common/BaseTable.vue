<script setup lang="ts">
interface Column {
  key: string
  title: string
  width?: string
}

defineProps<{ columns: Column[]; rows: Record<string, any>[]; loading?: boolean }>()
</script>

<template>
  <div class="overflow-hidden rounded-xl border border-outline-variant bg-white shadow-sm">
    <table class="min-w-full divide-y divide-outline-variant text-sm">
      <thead class="bg-surface">
        <tr>
          <th v-for="column in columns" :key="column.key" class="px-4 py-3 text-left font-semibold text-on-surface-variant" :style="{ width: column.width }">
            {{ column.title }}
          </th>
        </tr>
      </thead>
      <tbody class="divide-y divide-outline-variant">
        <tr v-if="loading">
          <td :colspan="columns.length" class="px-4 py-8 text-center text-on-surface-variant">加载中...</td>
        </tr>
        <tr v-else-if="rows.length === 0">
          <td :colspan="columns.length" class="px-4 py-8 text-center text-on-surface-variant">暂无数据</td>
        </tr>
        <tr v-for="(row, rowIndex) in rows" v-else :key="row.id || row.applicationId || row.userId || rowIndex" class="hover:bg-surface/70">
          <td v-for="column in columns" :key="column.key" class="px-4 py-3 text-on-surface">
            <slot :name="`cell-${column.key}`" :row="row" :value="row[column.key]">
              {{ row[column.key] }}
            </slot>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
