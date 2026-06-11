<template>
  <div class="page">
    <h1 class="page-title">对话管理</h1>
    <div class="card">
      <div class="filters">
        <input v-model="query.keyword" placeholder="搜索对话内容..." class="input" @keyup.enter="loadData" />
        <button class="btn-primary" @click="loadData">查询</button>
      </div>
      <el-table :data="tableData" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="user_id" label="用户ID" width="80" />
        <el-table-column prop="username" label="用户名" width="120" />
        <el-table-column prop="role" label="角色" width="90">
          <template #default="{ row }">
            <span class="badge" :class="row.role === 'user' ? 'badge-blue' : 'badge-purple'">{{ row.role }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="content" label="内容" min-width="300" show-overflow-tooltip />
        <el-table-column prop="emotion" label="情绪" width="90" />
        <el-table-column prop="created_at" label="时间" width="170" />
      </el-table>
      <div class="pager">
        <el-pagination v-model:current-page="query.page" v-model:page-size="query.size" :total="total" :page-sizes="[20,50,100]" layout="total, sizes, prev, pager, next" @size-change="loadData" @current-change="loadData" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { getConversations } from '@/api/chat'

const loading = ref(false)
const tableData = ref([])
const total = ref(0)
const query = ref({ page: 1, size: 20, userId: '', keyword: '' })

const loadData = async () => {
  loading.value = true
  try {
    const res = await getConversations(query.value)
    tableData.value = res.data.list || []
    total.value = res.data.total || 0
  } catch (err) { console.error(err) }
  finally { loading.value = false }
}

onMounted(loadData)
</script>

<style scoped>
.card {
  background: var(--card-bg);
  border-radius: var(--radius);
  box-shadow: var(--shadow);
  padding: 24px;
}
.filters { display: flex; gap: 12px; margin-bottom: 20px; }
.input {
  padding: 8px 14px;
  border: 1.5px solid var(--border);
  border-radius: 8px;
  font-size: 14px;
  width: 280px;
  outline: none;
  background: #f9fafb;
  transition: border-color 0.15s;
}
.input:focus { border-color: var(--accent); background: #fff; }
.btn-primary {
  padding: 8px 20px;
  border: none;
  border-radius: 8px;
  background: var(--accent);
  color: #fff;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
}
.pager { margin-top: 20px; display: flex; justify-content: flex-end; }
.badge { display: inline-block; padding: 2px 10px; border-radius: 9999px; font-size: 12px; font-weight: 600; }
.badge-blue { background: #eff6ff; color: #2563eb; }
.badge-purple { background: #f5f3ff; color: #7c3aed; }
</style>
