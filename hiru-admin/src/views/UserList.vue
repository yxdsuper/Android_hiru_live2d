<template>
  <div class="page">
    <h1 class="page-title">用户管理</h1>
    <div class="card">
      <el-table :data="tableData" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="username" label="用户名" width="150" />
        <el-table-column prop="email" label="邮箱" min-width="200" />
        <el-table-column prop="role" label="角色" width="100">
          <template #default="{ row }">
            <span class="badge" :class="row.role === 'admin' ? 'badge-purple' : 'badge-gray'">{{ row.role }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <span class="badge" :class="row.status === 1 ? 'badge-green' : 'badge-red'">{{ row.status === 1 ? '正常' : '禁用' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="created_at" label="注册时间" width="180" />
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <button class="btn btn-warn" @click="handleToggleStatus(row)">{{ row.status === 1 ? '禁用' : '启用' }}</button>
            <button class="btn btn-danger" @click="handleDelete(row)">删除</button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager">
        <el-pagination
          v-model:current-page="currentPage"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next"
          @size-change="loadData"
          @current-change="loadData"
        />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as userApi from '@/api/user'

const loading = ref(false)
const tableData = ref([])
const currentPage = ref(1)
const pageSize = ref(10)
const total = ref(0)

const loadData = async () => {
  loading.value = true
  try {
    const res = await userApi.getUsers({ page: currentPage.value, size: pageSize.value })
    tableData.value = res.data.list
    total.value = res.data.total
  } catch (err) { console.error(err) }
  finally { loading.value = false }
}

const handleToggleStatus = async (row) => {
  try {
    await userApi.updateUserStatus(row.id, row.status === 1 ? 0 : 1)
    ElMessage.success('操作成功')
    loadData()
  } catch (err) { console.error(err) }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm('确定删除该用户？此操作不可恢复', '确认', { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' })
    await userApi.deleteUser(row.id)
    ElMessage.success('已删除')
    loadData()
  } catch (err) { if (err !== 'cancel') console.error(err) }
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
.pager { margin-top: 20px; display: flex; justify-content: flex-end; }
.badge {
  display: inline-block;
  padding: 2px 10px;
  border-radius: 9999px;
  font-size: 12px;
  font-weight: 600;
}
.badge-green { background: #ecfdf5; color: #059669; }
.badge-red { background: #fef2f2; color: #dc2626; }
.badge-purple { background: #f5f3ff; color: #7c3aed; }
.badge-gray { background: #f3f4f6; color: #6b7280; }
.btn {
  padding: 4px 12px;
  border: none;
  border-radius: 6px;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  margin-right: 6px;
  transition: opacity 0.15s;
}
.btn:hover { opacity: 0.8; }
.btn-warn { background: #fef3c7; color: #92400e; }
.btn-danger { background: #fef2f2; color: #dc2626; }
</style>
