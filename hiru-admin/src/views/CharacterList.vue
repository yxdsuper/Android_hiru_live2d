<template>
  <div class="page">
    <h1 class="page-title">角色管理</h1>
    <div class="card">
      <div class="filters">
        <button class="btn-primary" @click="showAdd = true">添加角色</button>
      </div>

      <el-dialog v-model="showAdd" title="添加角色" width="480" :close-on-click-modal="false">
        <div class="field"><label>名称</label><input v-model="form.name" class="input" /></div>
        <div class="field"><label>描述</label><input v-model="form.description" class="input" /></div>
        <div class="field"><label>封面URL</label><input v-model="form.cover_url" class="input" /></div>
        <div class="field"><label>模型URL</label><input v-model="form.model_url" class="input" /></div>
        <template #footer>
          <button class="btn-cancel" @click="showAdd = false">取消</button>
          <button class="btn-primary" @click="handleCreate">创建</button>
        </template>
      </el-dialog>

      <el-table :data="list" v-loading="loading" style="width: 100%">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="name" label="名称" width="150" />
        <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
        <el-table-column prop="model_url" label="模型地址" min-width="200" show-overflow-tooltip />
        <el-table-column prop="is_public" label="公开" width="80">
          <template #default="{ row }">
            <span class="badge" :class="row.is_public === 1 ? 'badge-green' : 'badge-gray'">{{ row.is_public === 1 ? '是' : '否' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <button class="btn btn-danger" @click="handleDelete(row)">删除</button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as charApi from '@/api/character'

const loading = ref(false)
const list = ref([])
const showAdd = ref(false)
const form = ref({ name: '', description: '', cover_url: '', model_url: '' })

const loadData = async () => {
  loading.value = true
  try {
    const res = await charApi.getCharacters()
    list.value = res.data?.list || []
  } catch (err) { console.error(err) }
  finally { loading.value = false }
}

const handleCreate = async () => {
  if (!form.value.name || !form.value.model_url) {
    ElMessage.warning('名称和模型地址必填')
    return
  }
  try {
    await charApi.createCharacter(form.value)
    ElMessage.success('创建成功')
    showAdd.value = false
    form.value = { name: '', description: '', cover_url: '', model_url: '' }
    loadData()
  } catch (err) { console.error(err) }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm('确定删除该角色？', '确认', { type: 'warning' })
    await charApi.deleteCharacter(row.id)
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
.filters { margin-bottom: 20px; }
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
.btn-cancel {
  padding: 8px 20px;
  border: 1.5px solid var(--border);
  border-radius: 8px;
  background: #fff;
  color: var(--text-secondary);
  font-size: 14px;
  cursor: pointer;
  margin-right: 8px;
}
.field { margin-bottom: 16px; }
.field label { display: block; font-size: 13px; font-weight: 600; color: #374151; margin-bottom: 6px; }
.input {
  width: 100%;
  padding: 8px 12px;
  border: 1.5px solid var(--border);
  border-radius: 8px;
  font-size: 14px;
  outline: none;
  background: #f9fafb;
}
.input:focus { border-color: var(--accent); background: #fff; }
.btn {
  padding: 4px 12px;
  border: none;
  border-radius: 6px;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
}
.btn-danger { background: #fef2f2; color: #dc2626; }
.badge { display: inline-block; padding: 2px 10px; border-radius: 9999px; font-size: 12px; font-weight: 600; }
.badge-green { background: #ecfdf5; color: #059669; }
.badge-gray { background: #f3f4f6; color: #6b7280; }
</style>
