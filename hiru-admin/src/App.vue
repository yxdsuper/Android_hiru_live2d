<template>
  <div id="app">
    <el-container>
      <el-aside width="200px" v-if="isLoggedIn">
        <el-menu
          :default-active="activeMenu"
          class="el-menu-vertical-demo"
          router
        >
          <el-menu-item index="/">
            <el-icon><House /></el-icon>
            <span>首页</span>
          </el-menu-item>
          <el-menu-item index="/users">
            <el-icon><User /></el-icon>
            <span>用户管理</span>
          </el-menu-item>
          <el-menu-item index="/chat">
            <el-icon><ChatDotRound /></el-icon>
            <span>对话管理</span>
          </el-menu-item>
          <el-menu-item index="/characters">
            <el-icon><Avatar /></el-icon>
            <span>角色管理</span>
          </el-menu-item>
        </el-menu>
      </el-aside>
      <el-main>
        <router-view />
      </el-main>
    </el-container>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useStore } from '@/store'
import {
  House,
  User,
  ChatDotRound,
  Avatar,
} from '@element-plus/icons-vue'

const store = useStore()
const isLoggedIn = computed(() => !!store.token)
const activeMenu = computed(() => {
  return window.location.pathname
})
</script>

<style>
#app {
  height: 100vh;
}

.el-aside {
  border-right: 1px solid #e6e6e6;
}
</style>
