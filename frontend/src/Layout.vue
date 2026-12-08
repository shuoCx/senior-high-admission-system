<template>
  <el-container style="height: 100vh;">
    <!-- 左侧侧边栏 -->
    <el-aside :width="isCollapse ? '64px' : '200px'" style="transition: width 0.3s; background-color: #304156;">
      <div style="height: 60px; line-height: 60px; text-align: center; color: white; font-weight: bold;">
        {{ isCollapse ? '系统' : '录取模拟系统' }}
      </div>
      
      <!-- 菜单 -->
      <el-menu
        :default-active="$route.path"
        :collapse="isCollapse"
        background-color="#304156"
        text-color="#bfcbd9"
        active-text-color="#409EFF"
        router
      >
        <el-menu-item index="/data">
          <el-icon><Document /></el-icon>
          <template #title>数据管理</template>
        </el-menu-item>
        <el-menu-item index="/dispatch">
          <el-icon><VideoPlay /></el-icon>
          <template #title>投档执行</template>
        </el-menu-item>
        <el-menu-item index="/query">
          <el-icon><Search /></el-icon>
          <template #title>查询统计</template>
        </el-menu-item>
        <el-menu-item index="/experiment">
          <el-icon><DataAnalysis /></el-icon>
          <template #title>对照实验</template>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <!-- 右侧主体内容 -->
    <el-container>
      <!-- 顶部 Header 放折叠按钮 -->
      <el-header style="display: flex; align-items: center; border-bottom: 1px solid #ccc;">
        <el-button @click="toggleCollapse">
          {{ isCollapse ? '展开' : '收起' }}
        </el-button>
      </el-header>

      <!-- 页面内容渲染区 -->
      <el-main>
        <router-view></router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { ref } from 'vue'
import { Document, VideoPlay, Search, DataAnalysis } from '@element-plus/icons-vue'

const isCollapse = ref(false)

const toggleCollapse = () => {
  isCollapse.value = !isCollapse.value
}
</script>

<style scoped>
/* 消除 el-menu 自带的一点点边框 */
.el-menu {
  border-right: none;
}
</style>