<template>
  <div>
    <h1>欢迎使用 Hiru 管理后台</h1>
    <el-row :gutter="20" class="stats-row">
      <el-col :span="6">
        <el-card>
          <div class="stat-number">{{ stats.userCount }}</div>
          <div class="stat-label">总用户数</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card>
          <div class="stat-number">{{ stats.chatCount }}</div>
          <div class="stat-label">总对话数</div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card>
          <div class="stat-number">{{ stats.activeToday }}</div>
          <div class="stat-label">今日活跃</div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import statsApi from '@/api/stats'
import { ElMessage } from 'element-plus'

const stats = ref({
  userCount: 0,
  chatCount: 0,
  activeToday: 0
})

onMounted(async () => {
  try {
    const res = await statsApi.getOverview()
    stats.value = res.data
  } catch (err) {
    ElMessage.error('获取统计数据失败')
  }
})
</script>

<style scoped>
.stats-row {
  margin-top: 20px;
}
.stat-number {
  font-size: 32px;
  font-weight: bold;
  color: #409eff;
}
.stat-label {
  color: #999;
  margin-top: 8px;
}
</style>
