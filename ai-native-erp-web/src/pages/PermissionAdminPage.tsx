import { useEffect, useState } from 'react';
import {
  Alert, Button, Card, Checkbox, Col, Descriptions, Divider, Form, Input, InputNumber,
  Modal, Row, Select, Space, Table, Tabs, Tag, Typography, message
} from 'antd';
import { api } from '../api/client';
import { translateEnum } from '../i18n/enums';
import CreateModal from '../components/CreateModal';
import type { FormField } from '../components/CreateModal';

const { Title, Text, Paragraph } = Typography;

interface PermissionItem { code: string; name: string; module: string; resource: string; }
interface Role { role_id: string; name: string; code: string; permissions: string[] | string; description: string; }
interface User { user_id: string; username: string; real_name: string; role_code: string; role_id: string; data_scope: string; manager_id: string; dept: string; status: string; }

const SCOPE_LABELS: Record<string, string> = {
  self: '仅本人', dept: '本人+下属', all: '全部数据'
};

export default function PermissionAdminPage() {
  const [catalog, setCatalog] = useState<PermissionItem[]>([]);
  const [roles, setRoles] = useState<Role[]>([]);
  const [users, setUsers] = useState<User[]>([]);
  const [refresh, setRefresh] = useState(0);
  const [configRole, setConfigRole] = useState<Role | null>(null);
  const [checked, setChecked] = useState<string[]>([]);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    api.get('/auth/catalog').then((r: any) => setCatalog(r.data || [])).catch(() => undefined);
    api.get('/hr/roles?page=1&page_size=100').then((r: any) => setRoles(r.data?.items || [])).catch(() => undefined);
    api.get('/system/users?page=1&page_size=100').then((r: any) => setUsers(r.data?.items || [])).catch(() => undefined);
  }, [refresh]);

  const openConfig = (role: Role) => {
    setConfigRole(role);
    const perms = Array.isArray(role.permissions)
      ? role.permissions
      : String(role.permissions || '').split(',').filter(Boolean);
    setChecked(perms);
  };

  const savePermissions = async () => {
    if (!configRole) return;
    setSaving(true);
    try {
      await api.post(`/system/roles/${configRole.role_id}/permissions`, { permissions: checked });
      message.success(`已保存「${configRole.name}」的 ${checked.length} 项权限`);
      setConfigRole(null);
      setRefresh((k) => k + 1);
    } catch (e: any) {
      message.error(e.message || '保存失败');
    } finally {
      setSaving(false);
    }
  };

  const groupedCatalog: Record<string, PermissionItem[]> = {};
  catalog.forEach((p) => {
    (groupedCatalog[p.module] = groupedCatalog[p.module] || []).push(p);
  });

  const roleFields: FormField[] = [
    { name: 'name', label: '角色名称', required: true, placeholder: '如 销售主管' },
    { name: 'code', label: '角色编码', required: true, placeholder: '如 sales_manager' },
    { name: 'description', label: '说明', type: 'textarea' }
  ];

  const userFields: FormField[] = [
    { name: 'username', label: '用户名', required: true, placeholder: '登录用户名' },
    { name: 'real_name', label: '姓名', required: true, placeholder: '真实姓名' },
    { name: 'password', label: '初始密码', required: true, initialValue: '123456' },
    { name: 'role_id', label: '角色', type: 'select', required: true,
      options: roles.map((r) => ({ label: `${r.name}（${r.code}）`, value: r.role_id })) },
    { name: 'role_code', label: '角色编码', type: 'select', required: true,
      options: roles.map((r) => ({ label: r.code, value: r.code })) },
    { name: 'data_scope', label: '数据范围', type: 'select', required: true, initialValue: 'self',
      options: [{ label: '仅本人', value: 'self' }, { label: '本人+下属', value: 'dept' }, { label: '全部数据', value: 'all' }] },
    { name: 'manager_id', label: '直属上级', type: 'select',
      options: users.map((u) => ({ label: `${u.real_name}（${u.username}）`, value: u.user_id })) },
    { name: 'dept', label: '部门', placeholder: '如 销售一部' }
  ];

  return (
    <Space direction="vertical" size="middle" style={{ width: '100%' }}>
      <Alert type="info" showIcon message="权限模型说明"
        description={
          <div>
            <div><b>数据权限</b>：按用户直属上级构建组织树。self=仅本人创建的记录；dept=本人+所有下属；all=全部。列表自动按 created_by 过滤。</div>
            <div><b>操作权限</b>：以权限码（如 sales:order:create）控制，管理员在「角色权限」页勾选，前端菜单与按钮按权限码显隐。</div>
          </div>
        } />
      <Tabs items={[
        {
          key: 'roles', label: '角色权限配置',
          children: (
            <Card size="small" title="角色列表" extra={
              <CreateModal key={'r' + refresh} title="新建角色" buttonText="新建角色"
                fields={roleFields} endpoint="/hr/roles" onSuccess={() => setRefresh((k) => k + 1)} />
            }>
              <Table size="small" rowKey="role_id" pagination={false} dataSource={roles}
                columns={[
                  { title: '角色名称', dataIndex: 'name' },
                  { title: '编码', dataIndex: 'code' },
                  { title: '权限数', key: 'cnt', render: (_v, r) => {
                    const p = Array.isArray(r.permissions) ? r.permissions : String(r.permissions || '').split(',').filter(Boolean);
                    return <Tag color="blue">{p.length}</Tag>;
                  } },
                  { title: '说明', dataIndex: 'description', ellipsis: true },
                  { title: '操作', key: 'op', render: (_v, r) => <Button size="small" type="primary" onClick={() => openConfig(r)}>配置权限</Button> }
                ]} />
            </Card>
          )
        },
        {
          key: 'users', label: '用户管理',
          children: (
            <Card size="small" title="用户列表" extra={
              <CreateModal key={'u' + refresh} title="新建用户" buttonText="新建用户"
                fields={userFields} endpoint="/system/users" onSuccess={() => setRefresh((k) => k + 1)} />
            }>
              <Table size="small" rowKey="user_id" pagination={false} dataSource={users}
                columns={[
                  { title: '用户名', dataIndex: 'username' },
                  { title: '姓名', dataIndex: 'real_name' },
                  { title: '角色', dataIndex: 'role_code', render: (v) => <Tag>{translateEnum(v)}</Tag> },
                  { title: '数据范围', dataIndex: 'data_scope', render: (v) => SCOPE_LABELS[v] || translateEnum(v) },
                  { title: '直属上级', dataIndex: 'manager_id', render: (v) => users.find((u) => u.user_id === v)?.real_name || v || '—' },
                  { title: '部门', dataIndex: 'dept' },
                  { title: '状态', dataIndex: 'status', render: (v) => translateEnum(v) },
                  { title: '操作', key: 'op', render: (_v, r) => r.user_id === 'U001'
                    ? <Text type="secondary">内置</Text>
                    : <Button size="small" danger onClick={() => {
                      Modal.confirm({ title: `删除用户 ${r.real_name}？`, onOk: () =>
                        api.post(`/system/users/${r.user_id}/delete`, {}).then(() => {
                          message.success('已删除'); setRefresh((k) => k + 1);
                        }) });
                    }}>删除</Button> }
                ]} />
            </Card>
          )
        },
        {
          key: 'catalog', label: '权限码目录',
          children: (
            <Card size="small" title={`权限码（共 ${catalog.length} 项）`}>
              <Paragraph type="secondary">权限码格式：模块:资源:动作（list/create/update/delete）。角色勾选后即生效。</Paragraph>
              {Object.keys(groupedCatalog).map((mod) => (
                <div key={mod} style={{ marginBottom: 12 }}>
                  <Text strong>{translateEnum(mod)}</Text>
                  <div style={{ marginTop: 6 }}>
                    {groupedCatalog[mod].map((p) => <Tag key={p.code} style={{ marginBottom: 4 }}>{p.code} · {p.name}</Tag>)}
                  </div>
                </div>
              ))}
            </Card>
          )
        }
      ]} />

      <Modal title={configRole ? `配置权限 · ${configRole.name}` : '配置权限'}
        open={!!configRole} width={820} onOk={savePermissions} onCancel={() => setConfigRole(null)}
        okText="保存" cancelText="取消" confirmLoading={saving}>
        <Paragraph type="secondary">勾选该角色拥有的操作权限。数据权限在「用户管理」中按用户设置。</Paragraph>
        {Object.keys(groupedCatalog).map((mod) => (
          <div key={mod} style={{ marginBottom: 16 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 8 }}>
              <Text strong style={{ minWidth: 90 }}>{translateEnum(mod)}</Text>
              <Checkbox
                indeterminate={groupedCatalog[mod].some((p) => checked.includes(p.code)) &&
                  !groupedCatalog[mod].every((p) => checked.includes(p.code))}
                checked={groupedCatalog[mod].every((p) => checked.includes(p.code))}
                onChange={(e) => {
                  const codes = groupedCatalog[mod].map((p) => p.code);
                  setChecked((prev) => e.target.checked
                    ? Array.from(new Set([...prev, ...codes]))
                    : prev.filter((c) => !codes.includes(c)));
                }}>全选</Checkbox>
            </div>
            <Checkbox.Group value={checked} onChange={(v) => setChecked(v as string[])}
              options={groupedCatalog[mod].map((p) => ({ label: `${p.name}（${p.code}）`, value: p.code }))} />
            <Divider style={{ margin: '8px 0' }} />
          </div>
        ))}
      </Modal>
    </Space>
  );
}
