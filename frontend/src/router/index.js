import { createRouter, createWebHistory } from 'vue-router'

/**
 * 路由表。
 *
 * 基础框架阶段只有一个首页；组内协商页面清单后，
 * 在此追加子路由并配合 layout 组件做侧边栏菜单。
 */
const routes = [
  {
    path: '/',
    component: () => import('@/Layout.vue'),
    redirect: '/data', // 访问根路径时，默认跳到数据管理
    children: [
      {
        path: 'data',
        name: 'Data',
        component: () => import('@/views/DataView.vue'),
        meta: { title: '数据管理' }
      },
      {
        path: 'dispatch',
        name: 'Dispatch',
        component: () => import('@/views/DispatchView.vue'),
        meta: { title: '投档执行' }
      },
      {
        path: 'query',
        name: 'Query',
        component: () => import('@/views/QueryView.vue'),
        meta: { title: '查询统计' }
      },
      {
        path: 'experiment',
        name: 'Experiment',
        component: () => import('@/views/ExperimentView.vue'),
        meta: { title: '对照实验' }
      }
    ]
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.afterEach((to) => {
  const base = import.meta.env.VITE_APP_TITLE || '中考招生录取模拟系统'
  document.title = to.meta?.title ? `${to.meta.title} - ${base}` : base
})

export default router